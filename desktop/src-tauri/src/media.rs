use crate::{
    api::checked,
    state::{item_id, media_path, storage_error, validate_id, App, Download, Result, Transfer},
};
use axum::{
    body::Body,
    extract::{Path, State as AxumState},
    http::{header, HeaderMap, HeaderValue, Method, Request, Response, StatusCode, Uri},
    routing::get,
    Router,
};
use futures_util::StreamExt;
use regex::Regex;
use serde_json::{json, Value};
use std::sync::LazyLock;
use tauri::State;
use tokio::{io::AsyncWriteExt, sync::watch};
use tower::ServiceExt;
use tower_http::{cors::CorsLayer, services::ServeFile};

pub fn proxy(app: App, key: &str) -> Router {
    let origins = [
        HeaderValue::from_static("tauri://localhost"),
        HeaderValue::from_static("http://tauri.localhost"),
        HeaderValue::from_static("https://tauri.localhost"),
        HeaderValue::from_static("http://127.0.0.1:1420"),
    ];
    Router::new()
        .route(
            &format!("/{key}/server/{{profile}}/{{*path}}"),
            get(forward),
        )
        .route(&format!("/{key}/offline/{{profile}}/{{id}}"), get(local))
        .layer(
            CorsLayer::new()
                .allow_origin(origins)
                .allow_methods([Method::GET, Method::HEAD])
                .allow_headers([header::RANGE])
                .expose_headers([
                    header::CONTENT_LENGTH,
                    header::CONTENT_RANGE,
                    header::ACCEPT_RANGES,
                ]),
        )
        .with_state(app)
}

fn empty(status: StatusCode) -> Response<Body> {
    Response::builder()
        .status(status)
        .body(Body::empty())
        .unwrap()
}

async fn forward(
    AxumState(app): AxumState<App>,
    Path((profile, path)): Path<(String, String)>,
    method: Method,
    uri: Uri,
    headers: HeaderMap,
) -> Response<Body> {
    let Some(p) = app.profile_by_id(&profile) else {
        return empty(StatusCode::NOT_FOUND);
    };
    let lowercase = path.to_ascii_lowercase();
    let safe_image = lowercase.starts_with("items/") && lowercase.contains("/images/");
    let safe_stream = lowercase.starts_with("videos/") || lowercase.starts_with("audio/");
    if !(safe_image || safe_stream) {
        return empty(StatusCode::NOT_FOUND);
    }
    let path = uri.query().map(|q| format!("{path}?{q}")).unwrap_or(path);
    let Ok(mut request) = app.request(&p, method.clone(), &path) else {
        return empty(StatusCode::BAD_REQUEST);
    };
    if let Some(range) = headers.get(header::RANGE) {
        request = request.header(header::RANGE, range);
    }
    let Ok(upstream) = request.send().await else {
        return empty(StatusCode::BAD_GATEWAY);
    };
    let status = upstream.status();
    if !status.is_success() {
        return empty(if status.is_redirection() {
            StatusCode::BAD_GATEWAY
        } else {
            status
        });
    }
    let playlist = path.split('?').next().is_some_and(|p| p.ends_with(".m3u8"));
    let content_type = upstream
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    let is_playlist = playlist || content_type.to_ascii_lowercase().contains("mpegurl");
    if is_playlist && method != Method::HEAD {
        let Ok(body) = upstream.text().await else {
            return empty(StatusCode::BAD_GATEWAY);
        };
        let proxied = rewrite_playlist(&body, |s| {
            if s.starts_with('/') || s.contains("://") {
                media_path(&p.server, s)
                    .map(|path| app.media_url(&p, &path))
                    .unwrap_or_else(|| "about:blank".into())
            } else {
                s.into()
            }
        });
        return Response::builder()
            .header(header::CONTENT_TYPE, "application/vnd.apple.mpegurl")
            .header(header::CACHE_CONTROL, "no-store")
            .body(Body::from(proxied))
            .unwrap();
    }
    let mut response = Response::builder().status(status);
    for name in [
        header::CONTENT_TYPE,
        header::CONTENT_LENGTH,
        header::CONTENT_RANGE,
        header::ACCEPT_RANGES,
    ] {
        if let Some(value) = upstream.headers().get(&name) {
            response = response.header(name, value);
        }
    }
    if lowercase.contains("/subtitles/")
        && path.split('?').next().is_some_and(|p| p.ends_with(".vtt"))
    {
        let h = response.headers_mut().unwrap();
        h.insert(header::CONTENT_TYPE, HeaderValue::from_static("text/vtt; charset=utf-8"));
        h.insert(header::ACCESS_CONTROL_ALLOW_ORIGIN, HeaderValue::from_static("*"));
    }
    let is_trickplay = lowercase.contains("/trickplay/");
    response
        .header(
            header::CACHE_CONTROL,
            if safe_image || is_trickplay {
                "private, max-age=300"
            } else {
                "no-store"
            },
        )
        .body(Body::from_stream(upstream.bytes_stream()))
        .unwrap()
}

fn rewrite_playlist(body: &str, rewrite: impl Fn(&str) -> String) -> String {
    static URI: LazyLock<Regex> = LazyLock::new(|| Regex::new(r#"URI="([^"]+)""#).unwrap());
    body.lines()
        .map(|line| {
            if line.starts_with('#') {
                URI.replace_all(line, |m: &regex::Captures| {
                    format!("URI=\"{}\"", rewrite(&m[1]))
                })
                .into_owned()
            } else if line.trim().is_empty() {
                String::new()
            } else {
                rewrite(line.trim())
            }
        })
        .collect::<Vec<_>>()
        .join("\n")
        + "\n"
}

async fn local(
    AxumState(app): AxumState<App>,
    Path((profile, id)): Path<(String, String)>,
    request: Request<Body>,
) -> Response<Body> {
    if validate_id(&id).is_err() {
        return empty(StatusCode::BAD_REQUEST);
    }
    let Some(p) = app.profile_by_id(&profile) else {
        return empty(StatusCode::NOT_FOUND);
    };
    let Some(entry) = p.downloads.iter().find(|d| d.item["Id"] == id) else {
        return empty(StatusCode::NOT_FOUND);
    };
    let content_type = match entry.item["Container"]
        .as_str()
        .or(entry.item["MediaSources"][0]["Container"].as_str())
        .unwrap_or("")
        .split(',')
        .next()
        .unwrap_or("")
    {
        "mp4" | "m4v" | "mov" => "video/mp4",
        "webm" => "video/webm",
        "mkv" => "video/x-matroska",
        _ => "application/octet-stream",
    };
    let mut response = ServeFile::new(app.local_file(&p.id, &id))
        .oneshot(request)
        .await
        .expect("ServeFile is infallible")
        .map(Body::new);
    if response.status().is_success() {
        response
            .headers_mut()
            .insert(header::CONTENT_TYPE, HeaderValue::from_static(content_type));
    }
    response
}

#[tauri::command]
pub fn downloads(app: State<'_, App>) -> Result<Value> {
    let p = app.profile()?;
    let prefix = format!("{}-", p.id);
    let transfers = app.transfers.lock().unwrap();
    let inflight: Vec<_> = transfers
        .iter()
        .filter_map(|(key, d)| {
            key.strip_prefix(&prefix)
                .map(|id| json!({"id":id,"received":d.received,"total":d.total}))
        })
        .collect();
    let items: Vec<_> = p
        .downloads
        .iter()
        .map(|d| {
            let mut item = app.decorate(&p, d.item.clone());
            item["OfflinePosition"] = json!(d.position);
            item["OfflineBytes"] = json!(d.bytes);
            item
        })
        .collect();
    Ok(json!({"items":items,"inflight":inflight}))
}

#[tauri::command]
pub async fn download(app: State<'_, App>, item: Value) -> Result<()> {
    let id = item_id(&item)?.to_owned();
    let p = app.profile()?;
    let key = format!("{}-{id}", p.id);
    let (tx, mut rx) = watch::channel(false);
    {
        let mut transfers = app.transfers.lock().unwrap();
        let latest = app.profile_by_id(&p.id).ok_or("The profile was removed.")?;
        if latest.downloads.iter().any(|d| d.item["Id"] == id) {
            return Ok(());
        }
        if transfers.contains_key(&key) {
            return Err("This title is already downloading.".into());
        }
        transfers.insert(
            key.clone(),
            Transfer {
                received: 0,
                total: None,
                cancel: tx,
            },
        );
    }
    let final_file = app.local_file(&p.id, &id);
    let temp_file = final_file.with_extension("part");
    let result = async {
        let request = app.request(&p, Method::GET, &format!("Items/{id}/Download"))?;
        let response = tokio::select! {
            result = checked(request) => result?,
            _ = rx.changed() => return Ok(()),
        };
        let mut file = tokio::fs::File::create(&temp_file)
            .await
            .map_err(storage_error)?;
        if let Some(t) = app.transfers.lock().unwrap().get_mut(&key) {
            t.total = response.content_length();
        }
        let mut stream = response.bytes_stream();
        let mut received = 0u64;
        loop {
            let chunk = tokio::select! {
                chunk = stream.next() => chunk,
                _ = rx.changed() => return Ok(()),
            };
            let Some(chunk) = chunk else {
                break;
            };
            let bytes = chunk.map_err(|_| "The server interrupted this download.")?;
            file.write_all(&bytes).await.map_err(storage_error)?;
            received += bytes.len() as u64;
            if let Some(t) = app.transfers.lock().unwrap().get_mut(&key) {
                t.received = received;
            }
        }
        file.sync_all().await.map_err(storage_error)?;
        drop(file);
        tokio::fs::rename(&temp_file, &final_file)
            .await
            .map_err(storage_error)?;
        let saved = app.edit_profile(&p.id, |p| {
            p.downloads.push(Download {
                item,
                bytes: received,
                position: 0.0,
            });
            Ok(())
        });
        if saved.is_err() {
            let _ = tokio::fs::remove_file(&final_file).await;
        }
        saved
    }
    .await;
    let _ = tokio::fs::remove_file(temp_file).await;
    app.transfers.lock().unwrap().remove(&key);
    result
}

#[tauri::command]
pub async fn remove_download(app: State<'_, App>, id: String) -> Result<()> {
    validate_id(&id)?;
    let p = app.profile()?;
    if let Some(transfer) = app.transfers.lock().unwrap().get(&format!("{}-{id}", p.id)) {
        let _ = transfer.cancel.send(true);
        return Ok(());
    }
    match tokio::fs::remove_file(app.local_file(&p.id, &id)).await {
        Err(e) if e.kind() != std::io::ErrorKind::NotFound => return Err(storage_error(e)),
        _ => {}
    }
    app.edit_profile(&p.id, |p| {
        p.downloads.retain(|d| d.item["Id"] != id);
        Ok(())
    })
}

#[tauri::command]
pub fn offline_playback(app: State<'_, App>, id: String) -> Result<Value> {
    validate_id(&id)?;
    let p = app.profile()?;
    if !p.downloads.iter().any(|d| d.item["Id"] == id) || !app.local_file(&p.id, &id).is_file() {
        return Err("The downloaded file is missing.".into());
    }
    Ok(json!({"url":app.offline_url(&p,&id),"method":"DirectPlay","tracks":[],"segments":[]}))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn playlist_rewrites_segments_and_embedded_uri_attributes() {
        let input = "#EXTM3U\n#EXT-X-MAP:URI=\"/Videos/a/init.mp4\"\n/Videos/a/1.m4s\n2.m4s\n";
        let rewritten = rewrite_playlist(input, |path| {
            if path.starts_with('/') {
                format!("http://127.0.0.1/bridge{path}")
            } else {
                path.into()
            }
        });
        assert!(rewritten.contains("URI=\"http://127.0.0.1/bridge/Videos/a/init.mp4\""));
        assert!(rewritten.contains("\nhttp://127.0.0.1/bridge/Videos/a/1.m4s\n2.m4s\n"));
    }
}
