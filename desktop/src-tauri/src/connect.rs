use crate::{
    api::checked,
    state::{server_path, validate_id, App, Profile, Result},
};
use futures_util::{SinkExt, StreamExt};
use reqwest::{Method, Url};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::time::Duration;
use tauri::{AppHandle, Emitter, State};
use tokio::sync::Notify;
use tokio_tungstenite::{
    connect_async,
    tungstenite::{
        client::IntoClientRequest,
        http::header::{HeaderValue, AUTHORIZATION},
        Message,
    },
};

const FIELDS: &str = "Overview,Genres,ProductionYear,OfficialRating,CommunityRating,MediaSources,People,ChildCount,ParentId,SeriesId,SeriesPrimaryImageTag,ParentBackdropItemId,ParentBackdropImageTags,ProviderIds";

#[derive(Clone, Debug, Serialize)]
pub struct RemoteSession {
    pub id: String,
    pub device_id: String,
    pub device_name: String,
    pub client: String,
    pub user_name: String,
    pub supports_remote: bool,
    pub is_paused: bool,
    pub is_muted: bool,
    pub volume: Option<i64>,
    pub position_ticks: Option<i64>,
    pub now_playing: Option<Value>,
}

#[derive(Clone, Debug, Serialize)]
pub struct IncomingPlay {
    pub item: Value,
    pub start_position_ticks: Option<i64>,
    pub audio_stream_index: Option<i32>,
    pub subtitle_stream_index: Option<i32>,
}

#[derive(Clone, Debug, Serialize)]
pub struct IncomingPlaystate {
    pub command: String,
    pub seek_position_ticks: Option<i64>,
}

#[derive(Clone, Debug, Serialize)]
pub struct IncomingCommand {
    pub name: String,
    pub arguments: Value,
}

#[derive(Deserialize)]
struct SocketEnvelope {
    #[serde(rename = "MessageType")]
    message_type: Option<String>,
    #[serde(rename = "Data")]
    data: Option<Value>,
}

pub fn websocket_url(server: &str, token: &str, device_id: &str) -> Result<String> {
    let mut url: Url = server_path(server, "socket")?;
    let ws_scheme = match url.scheme() {
        "https" => "wss",
        "http" => "ws",
        _ => return Err("Unsupported Jellyfin server scheme.".into()),
    };
    url.set_scheme(ws_scheme)
        .map_err(|_| "Could not build Jellyfin WebSocket address.".to_string())?;
    url.query_pairs_mut()
        .append_pair("api_key", token)
        .append_pair("deviceId", device_id);
    Ok(url.into())
}

async fn register_capabilities(app: &App, profile: &Profile) {
    let payload = json!({
        "PlayableMediaTypes": ["Video"],
        "SupportedCommands": [
            "MoveUp",
            "MoveDown",
            "MoveLeft",
            "MoveRight",
            "PageUp",
            "PageDown",
            "Select",
            "Back",
            "GoHome",
            "GoToSettings",
            "GoToSearch",
            "SendString",
            "DisplayMessage",
            "SetVolume",
            "VolumeUp",
            "VolumeDown",
            "ToggleMute",
            "ToggleFullscreen",
            "SetAudioStreamIndex",
            "SetSubtitleStreamIndex",
        ],
        "SupportsMediaControl": true,
        "SupportsPersistentIdentifier": true,
    });
    if let Ok(req) = app.request(profile, Method::POST, "Sessions/Capabilities/Full") {
        let _ = req.json(&payload).send().await;
    }
}

async fn handle_socket_message(handle: &AppHandle, app: &App, profile: &Profile, raw: &str) {
    let Ok(env) = serde_json::from_str::<SocketEnvelope>(raw) else {
        return;
    };
    let Some(kind) = env.message_type.as_deref() else {
        return;
    };
    let data = env.data.unwrap_or(Value::Null);
    match kind {
        "Play" => {
            let Some(item_id) = data["ItemIds"]
                .as_array()
                .and_then(|arr| arr.first())
                .and_then(Value::as_str)
            else {
                return;
            };
            if validate_id(item_id).is_err() {
                return;
            }
            let query = [("UserId", profile.user_id.as_str()), ("Fields", FIELDS)];
            if let Ok(item) = app.get(profile, &format!("Items/{item_id}"), &query).await {
                let decorated = app.decorate(profile, item);
                let _ = handle.emit(
                    "connect:play",
                    IncomingPlay {
                        item: decorated,
                        start_position_ticks: data["StartPositionTicks"].as_i64(),
                        audio_stream_index: data["AudioStreamIndex"]
                            .as_i64()
                            .and_then(|v| i32::try_from(v).ok()),
                        subtitle_stream_index: data["SubtitleStreamIndex"]
                            .as_i64()
                            .and_then(|v| i32::try_from(v).ok()),
                    },
                );
            }
        }
        "Playstate" => {
            if let Some(command) = data["Command"].as_str() {
                let _ = handle.emit(
                    "connect:playstate",
                    IncomingPlaystate {
                        command: command.to_string(),
                        seek_position_ticks: data["SeekPositionTicks"].as_i64(),
                    },
                );
            }
        }
        "GeneralCommand" => {
            if let Some(name) = data["Name"].as_str() {
                let _ = handle.emit(
                    "connect:command",
                    IncomingCommand {
                        name: name.to_string(),
                        arguments: data["Arguments"].clone(),
                    },
                );
            }
        }
        _ => {}
    }
}

pub fn spawn(handle: AppHandle, app: App, notify: std::sync::Arc<Notify>) {
    tauri::async_runtime::spawn(async move {
        loop {
            let Ok(profile) = app.profile() else {
                notify.notified().await;
                continue;
            };
            let Ok(ws_url) = websocket_url(&profile.server, &profile.token, &app.device) else {
                tokio::select! {
                    _ = tokio::time::sleep(Duration::from_secs(15)) => {}
                    _ = notify.notified() => {}
                }
                continue;
            };
            let Ok(mut ws_req) = ws_url.as_str().into_client_request() else {
                tokio::select! {
                    _ = tokio::time::sleep(Duration::from_secs(15)) => {}
                    _ = notify.notified() => {}
                }
                continue;
            };
            if let Ok(auth_val) = HeaderValue::from_str(&app.auth(Some(&profile.token))) {
                ws_req.headers_mut().insert(AUTHORIZATION, auth_val);
            }

            let connected = tokio::select! {
                res = connect_async(ws_req) => Some(res),
                _ = notify.notified() => None,
            };

            let Some(Ok((ws_stream, _))) = connected else {
                tokio::select! {
                    _ = tokio::time::sleep(Duration::from_secs(6)) => {}
                    _ = notify.notified() => {}
                }
                continue;
            };

            // Register capabilities after the WebSocket is attached so Jellyfin marks SupportsRemoteControl=true.
            register_capabilities(&app, &profile).await;

            let (mut write, mut read) = ws_stream.split();
            let mut keepalive = tokio::time::interval(Duration::from_secs(25));
            keepalive.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
            // Skip immediate tick
            keepalive.tick().await;

            loop {
                tokio::select! {
                    _ = notify.notified() => {
                        let _ = write.close().await;
                        break;
                    }
                    _ = keepalive.tick() => {
                        let msg = json!({"MessageType": "KeepAlive"}).to_string();
                        if write.send(Message::Text(msg.into())).await.is_err() {
                            break;
                        }
                    }
                    frame = read.next() => {
                        match frame {
                            Some(Ok(Message::Text(text))) => {
                                if text.contains("\"ForceKeepAlive\"") {
                                    let reply = json!({"MessageType": "KeepAlive"}).to_string();
                                    let _ = write.send(Message::Text(reply.into())).await;
                                }
                                handle_socket_message(&handle, &app, &profile, text.as_str()).await;
                            }
                            Some(Ok(Message::Ping(bytes))) => {
                                if write.send(Message::Pong(bytes)).await.is_err() {
                                    break;
                                }
                            }
                            Some(Ok(Message::Close(_))) | Some(Err(_)) | None => break,
                            _ => {}
                        }
                    }
                }
            }

            tokio::select! {
                _ = tokio::time::sleep(Duration::from_secs(4)) => {}
                _ = notify.notified() => {}
            }
        }
    });
}

fn parse_sessions(app: &App, profile: &Profile, raw: Value) -> Vec<RemoteSession> {
    let mut sessions: Vec<RemoteSession> = raw
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|entry| {
            let id = entry["Id"].as_str()?.to_string();
            let device_id = entry["DeviceId"].as_str().unwrap_or_default().to_string();
            if device_id == app.device {
                return None;
            }
            let supports_remote = entry["SupportsRemoteControl"].as_bool().unwrap_or(false);
            let has_now_playing = entry["NowPlayingItem"].is_object();
            if !supports_remote && !has_now_playing {
                return None;
            }
            let now_playing = entry["NowPlayingItem"]
                .as_object()
                .map(|_| app.decorate(profile, entry["NowPlayingItem"].clone()));
            let play_state = &entry["PlayState"];
            Some(RemoteSession {
                id,
                device_id,
                device_name: entry["DeviceName"]
                    .as_str()
                    .filter(|s| !s.is_empty())
                    .unwrap_or("Jellyfin Device")
                    .to_string(),
                client: entry["Client"]
                    .as_str()
                    .filter(|s| !s.is_empty())
                    .unwrap_or("Jellyfin")
                    .to_string(),
                user_name: entry["UserName"].as_str().unwrap_or_default().to_string(),
                supports_remote,
                is_paused: play_state["IsPaused"].as_bool().unwrap_or(false),
                is_muted: play_state["IsMuted"].as_bool().unwrap_or(false),
                volume: play_state["VolumeLevel"].as_i64(),
                position_ticks: play_state["PositionTicks"].as_i64(),
                now_playing,
            })
        })
        .collect();
    sessions.sort_by(|a, b| {
        b.now_playing
            .is_some()
            .cmp(&a.now_playing.is_some())
            .then_with(|| a.device_name.cmp(&b.device_name))
    });
    sessions
}

#[tauri::command]
pub async fn connect_devices(app: State<'_, App>) -> Result<Vec<RemoteSession>> {
    let profile = app.profile()?;
    let controllable = app
        .get(
            &profile,
            "Sessions",
            &[("ControllableByUserId", profile.user_id.as_str())],
        )
        .await?;
    let mut sessions = parse_sessions(&app, &profile, controllable);
    // Also surface any active same-user sessions that are currently playing even if they don't expose remote control.
    if let Ok(active) = app
        .get(&profile, "Sessions", &[("ActiveWithinSeconds", "120")])
        .await
    {
        if let Some(arr) = active.as_array() {
            let own_playing: Vec<Value> = arr
                .iter()
                .filter(|entry| {
                    entry["UserId"].as_str() == Some(profile.user_id.as_str())
                        && entry["NowPlayingItem"].is_object()
                })
                .cloned()
                .collect();
            for extra in parse_sessions(&app, &profile, Value::Array(own_playing)) {
                if !sessions.iter().any(|s| s.id == extra.id) {
                    sessions.push(extra);
                }
            }
            sessions.sort_by(|a, b| {
                b.now_playing
                    .is_some()
                    .cmp(&a.now_playing.is_some())
                    .then_with(|| a.device_name.cmp(&b.device_name))
            });
        }
    }
    Ok(sessions)
}

#[tauri::command]
pub async fn connect_handoff(
    app: State<'_, App>,
    session_id: String,
    item_id: String,
    position_seconds: f64,
    audio_stream_index: Option<i32>,
    subtitle_stream_index: Option<i32>,
) -> Result<()> {
    validate_id(&session_id)?;
    validate_id(&item_id)?;
    let profile = app.profile()?;
    let ticks = (position_seconds.max(0.0) * 10_000_000.0) as u64;
    let ticks_str = ticks.to_string();
    let audio_str = audio_stream_index.map(|v| v.to_string());
    let sub_str = subtitle_stream_index.map(|v| v.to_string());
    let mut query: Vec<(&str, &str)> = vec![
        ("PlayCommand", "PlayNow"),
        ("ItemIds", &item_id),
        ("StartPositionTicks", &ticks_str),
    ];
    if let Some(ref a) = audio_str {
        query.push(("AudioStreamIndex", a));
    }
    if let Some(ref s) = sub_str {
        query.push(("SubtitleStreamIndex", s));
    }
    let req = app
        .request(&profile, Method::POST, &format!("Sessions/{session_id}/Playing"))?
        .query(&query);
    checked(req).await?;
    Ok(())
}

#[tauri::command]
pub async fn connect_playstate(
    app: State<'_, App>,
    session_id: String,
    command: String,
    seek_seconds: Option<f64>,
) -> Result<()> {
    validate_id(&session_id)?;
    let allowed = [
        "PlayPause",
        "Pause",
        "Unpause",
        "Stop",
        "Seek",
        "NextTrack",
        "PreviousTrack",
    ];
    if !allowed.contains(&command.as_str()) {
        return Err("Unsupported remote playback command.".into());
    }
    let profile = app.profile()?;
    let path = format!("Sessions/{session_id}/Playing/{command}");
    let mut req = app.request(&profile, Method::POST, &path)?;
    if let Some(seconds) = seek_seconds {
        let ticks = (seconds.max(0.0) * 10_000_000.0) as u64;
        req = req.query(&[("SeekPositionTicks", ticks.to_string())]);
    }
    checked(req).await?;
    Ok(())
}

#[tauri::command]
pub async fn connect_command(
    app: State<'_, App>,
    session_id: String,
    name: String,
    arguments: Option<Value>,
) -> Result<()> {
    validate_id(&session_id)?;
    let allowed = [
        "MoveUp",
        "MoveDown",
        "MoveLeft",
        "MoveRight",
        "PageUp",
        "PageDown",
        "Select",
        "Back",
        "GoHome",
        "GoToSettings",
        "GoToSearch",
        "SetVolume",
        "VolumeUp",
        "VolumeDown",
        "ToggleMute",
        "ToggleFullscreen",
        "SendString",
        "SetAudioStreamIndex",
        "SetSubtitleStreamIndex",
    ];
    if !allowed.contains(&name.as_str()) {
        return Err("Unsupported remote command.".into());
    }
    let profile = app.profile()?;
    let body = json!({
        "Name": name,
        "Arguments": arguments.unwrap_or_else(|| json!({})),
    });
    let req = app
        .request(&profile, Method::POST, &format!("Sessions/{session_id}/Command"))?
        .json(&body);
    checked(req).await?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn websocket_url_preserves_subpath_and_switches_scheme() {
        let http = websocket_url("http://192.168.1.5:8096/", "tok123", "dev1").unwrap();
        assert_eq!(
            http,
            "ws://192.168.1.5:8096/socket?api_key=tok123&deviceId=dev1"
        );

        let https =
            websocket_url("https://media.example.com/jellyfin/", "tok123", "dev1").unwrap();
        assert_eq!(
            https,
            "wss://media.example.com/jellyfin/socket?api_key=tok123&deviceId=dev1"
        );
    }
}
