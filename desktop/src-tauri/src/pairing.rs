use crate::state::{server_path, App, Profile, Result};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine as _};
use qrcode::{render::svg, EcLevel, QrCode};
use serde::Serialize;
use serde_json::{json, Value};
use tauri::State;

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
}

fn build_pairing_uri(profile: &Profile, server_id: Option<&str>) -> Result<String> {
    let mut jellyfin = json!({
        "url": profile.server.trim_end_matches('/'),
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
    if let Some(seerr) = &profile.seerr {
        root["s"] = seerr.pairing_payload();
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
pub async fn create_pairing_qr(app: State<'_, App>) -> Result<PairingQr> {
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

    let code = build_pairing_uri(&profile, server_id.as_deref())?;
    let svg = render_qr_svg(&code)?;
    let (seerr_user, seerr_url) = match &profile.seerr {
        Some(conn) => {
            let (name, addr) = conn.pairing_label();
            (Some(name.to_string()), Some(addr.to_string()))
        }
        None => (None, None),
    };

    Ok(PairingQr {
        svg,
        code,
        server_name: profile.server_name,
        server_url: profile.server,
        user_name: profile.user,
        has_seerr: profile.seerr.is_some(),
        seerr_user,
        seerr_url,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::state::Preferences;

    fn sample_profile() -> Profile {
        Profile {
            id: "prof-1".into(),
            server: "http://192.168.1.10:8096/".into(),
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
        let p = sample_profile();
        let uri = build_pairing_uri(&p, Some("srv-abc")).unwrap();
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
}
