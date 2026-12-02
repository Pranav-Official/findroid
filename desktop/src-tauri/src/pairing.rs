use crate::state::{server_path, server_url, App, Profile, Result};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine as _};
use qrcode::{render::svg, EcLevel, QrCode};
use serde::Serialize;
use serde_json::{json, Value};
use std::net::{IpAddr, Ipv4Addr, UdpSocket};
use tauri::State;

#[derive(Clone, Debug, Serialize)]
pub struct HostOption {
    pub label: String,
    pub host: String,
}

#[derive(Clone, Debug, Serialize)]
pub struct PairingQr {
    pub svg: String,
    pub code: String,
    pub server_name: String,
    pub server_url: String,
    pub user_name: String,
    pub has_seerr: bool,
    pub seerr_user: Option<String>,
    pub seerr_url: Option<String>,
    pub active_host: Option<String>,
    pub suggested_hosts: Vec<HostOption>,
}

fn is_loopback_host(host: &str) -> bool {
    let h = host.trim_matches(|c| c == '[' || c == ']');
    h.eq_ignore_ascii_case("localhost")
        || h == "0.0.0.0"
        || h.parse::<IpAddr>().is_ok_and(|ip| ip.is_loopback() || ip.is_unspecified())
}

fn probe_outbound_ipv4(target: &str) -> Option<Ipv4Addr> {
    let socket = UdpSocket::bind("0.0.0.0:0").ok()?;
    socket.connect(target).ok()?;
    match socket.local_addr().ok()?.ip() {
        IpAddr::V4(v4) if !v4.is_loopback() && !v4.is_unspecified() => Some(v4),
        _ => None,
    }
}

fn is_tailscale_ipv4(ip: Ipv4Addr) -> bool {
    let o = ip.octets();
    o[0] == 100 && (64..=127).contains(&o[1])
}

fn detect_host_options() -> Vec<HostOption> {
    let mut out = Vec::new();
    if let Some(lan) = probe_outbound_ipv4("1.1.1.1:80").or_else(|| probe_outbound_ipv4("192.168.1.1:80")) {
        let label = if is_tailscale_ipv4(lan) {
            "Tailscale"
        } else {
            "Home Wi-Fi"
        };
        out.push(HostOption {
            label: label.to_string(),
            host: lan.to_string(),
        });
    }
    if let Some(ts) = probe_outbound_ipv4("100.100.100.100:80") {
        let host = ts.to_string();
        if is_tailscale_ipv4(ts) && !out.iter().any(|o| o.host == host) {
            out.push(HostOption {
                label: "Tailscale".to_string(),
                host,
            });
        }
    }
    out
}

fn rewrite_host(raw_url: &str, replacement_host: &str) -> String {
    let Ok(mut parsed) = server_url(raw_url) else {
        return raw_url.trim_end_matches('/').to_string();
    };
    if parsed.set_host(Some(replacement_host)).is_ok() {
        parsed.to_string().trim_end_matches('/').to_string()
    } else {
        raw_url.trim_end_matches('/').to_string()
    }
}

fn resolve_pairing_urls(
    profile: &Profile,
    host_override: Option<&str>,
    suggested: &[HostOption],
) -> (String, Option<Value>, Option<String>, Option<String>) {
    let parsed_jf = server_url(&profile.server).ok();
    let jf_host = parsed_jf
        .as_ref()
        .and_then(|u| u.host_str())
        .unwrap_or_default();
    let effective_host = host_override
        .map(str::trim)
        .filter(|h| !h.is_empty() && !is_loopback_host(h))
        .map(String::from)
        .or_else(|| {
            if is_loopback_host(jf_host) {
                suggested.first().map(|o| o.host.clone())
            } else {
                None
            }
        });

    let jf_url = match &effective_host {
        Some(host) => rewrite_host(&profile.server, host),
        None => profile.server.trim_end_matches('/').to_string(),
    };

    let (seerr_payload, seerr_url) = match &profile.seerr {
        Some(conn) => {
            let mut payload = conn.pairing_payload();
            let raw_seerr_url = payload["url"].as_str().unwrap_or_default().to_string();
            let seerr_host = server_url(&raw_seerr_url)
                .ok()
                .and_then(|u| u.host_str().map(String::from))
                .unwrap_or_default();
            let follow_jf = payload["fj"].as_bool().unwrap_or(false);
            let final_seerr_url = match &effective_host {
                Some(host) if follow_jf || is_loopback_host(&seerr_host) => {
                    rewrite_host(&raw_seerr_url, host)
                }
                _ => raw_seerr_url.trim_end_matches('/').to_string(),
            };
            payload["url"] = Value::String(final_seerr_url.clone());
            (Some(payload), Some(final_seerr_url))
        }
        None => (None, None),
    };

    (jf_url, seerr_payload, seerr_url, effective_host)
}

fn build_pairing_uri(
    profile: &Profile,
    server_id: Option<&str>,
    jf_url: &str,
    seerr_payload: Option<&Value>,
) -> Result<String> {
    let mut jellyfin = json!({
        "url": jf_url.trim_end_matches('/'),
        "sn": profile.server_name,
        "uid": profile.user_id,
        "un": profile.user,
        "tok": profile.token,
    });
    if let Some(sid) = server_id.filter(|s| !s.is_empty()) {
        jellyfin["sid"] = Value::String(sid.to_string());
    }
    let mut root = json!({
        "v": 1,
        "j": jellyfin,
    });
    if let Some(seerr) = seerr_payload {
        root["s"] = seerr.clone();
    }
    let bytes = serde_json::to_vec(&root).map_err(|e| e.to_string())?;
    let encoded = URL_SAFE_NO_PAD.encode(bytes);
    Ok(format!("findroid://pair?v=1&d={encoded}"))
}

fn render_qr_svg(uri: &str) -> Result<String> {
    let qr = QrCode::with_error_correction_level(uri.as_bytes(), EcLevel::L)
        .or_else(|_| QrCode::new(uri.as_bytes()))
        .map_err(|e| format!("Could not generate QR code: {e}"))?;
    let svg_xml = qr
        .render::<svg::Color>()
        .min_dimensions(260, 260)
        .quiet_zone(true)
        .dark_color(svg::Color("#151022"))
        .light_color(svg::Color("#FFFFFF"))
        .build();
    Ok(svg_xml)
}

#[tauri::command]
pub async fn create_pairing_qr(
    app: State<'_, App>,
    host_override: Option<String>,
) -> Result<PairingQr> {
    let profile = app.profile()?;
    let server_id = if let Ok(url) = server_path(&profile.server, "System/Info/Public") {
        match app.client.get(url).send().await {
            Ok(resp) if resp.status().is_success() => resp
                .json::<Value>()
                .await
                .ok()
                .and_then(|v| v["Id"].as_str().map(String::from)),
            _ => None,
        }
    } else {
        None
    };

    let suggested_hosts = detect_host_options();
    let (jf_url, seerr_payload, seerr_url, active_host) =
        resolve_pairing_urls(&profile, host_override.as_deref(), &suggested_hosts);

    let code = build_pairing_uri(&profile, server_id.as_deref(), &jf_url, seerr_payload.as_ref())?;
    let svg = render_qr_svg(&code)?;
    let seerr_user = profile
        .seerr
        .as_ref()
        .map(|conn| conn.pairing_label().0.to_string());

    Ok(PairingQr {
        svg,
        code,
        server_name: profile.server_name,
        server_url: jf_url,
        user_name: profile.user,
        has_seerr: seerr_payload.is_some(),
        seerr_user,
        seerr_url,
        active_host,
        suggested_hosts,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::state::Preferences;

    fn sample_profile(server: &str) -> Profile {
        Profile {
            id: "prof-1".into(),
            server: server.into(),
            server_name: "Home Server".into(),
            user: "Pranav".into(),
            user_id: "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa".into(),
            token: "tok-secret-123".into(),
            admin: true,
            seerr: None,
            preferences: Preferences::default(),
            later: vec![],
            downloads: vec![],
        }
    }

    #[test]
    fn pairing_uri_round_trips_and_renders_svg() {
        let p = sample_profile("http://192.168.1.10:8096/");
        let uri = build_pairing_uri(&p, Some("srv-abc"), "http://192.168.1.10:8096", None).unwrap();
        assert!(uri.starts_with("findroid://pair?v=1&d="));
        let encoded = uri.split("d=").nth(1).unwrap();
        let decoded = URL_SAFE_NO_PAD.decode(encoded).unwrap();
        let json: Value = serde_json::from_slice(&decoded).unwrap();
        assert_eq!(json["v"], 1);
        assert_eq!(json["j"]["url"], "http://192.168.1.10:8096");
        assert_eq!(json["j"]["sid"], "srv-abc");
        assert_eq!(json["j"]["un"], "Pranav");
        assert_eq!(json["j"]["tok"], "tok-secret-123");

        let svg = render_qr_svg(&uri).unwrap();
        assert!(svg.contains("<svg"));
        assert!(svg.contains("#151022"));
    }

    #[test]
    fn localhost_profile_is_rewritten_to_lan_host() {
        let p = sample_profile("http://localhost:8096/");
        let suggested = vec![
            HostOption {
                label: "Home Wi-Fi".into(),
                host: "192.168.1.9".into(),
            },
            HostOption {
                label: "Tailscale".into(),
                host: "100.124.152.67".into(),
            },
        ];
        let (jf_url, _, _, active) = resolve_pairing_urls(&p, None, &suggested);
        assert_eq!(jf_url, "http://192.168.1.9:8096");
        assert_eq!(active.as_deref(), Some("192.168.1.9"));

        let (ts_url, _, _, ts_active) =
            resolve_pairing_urls(&p, Some("100.124.152.67"), &suggested);
        assert_eq!(ts_url, "http://100.124.152.67:8096");
        assert_eq!(ts_active.as_deref(), Some("100.124.152.67"));
    }
}
