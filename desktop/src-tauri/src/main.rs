#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod api;
mod media;
mod seerr;
mod state;

use state::{App, Config};
use std::{
    collections::HashMap,
    fs,
    sync::{Arc, Mutex},
    time::{Duration, Instant},
};
use tauri::Manager;
use uuid::Uuid;

fn main() {
    // Avoid GPU buffer interchange for video on Linux. Some WebKitGTK and driver
    // combinations render those frames as green even while decoding audio correctly.
    #[cfg(target_os = "linux")]
    for key in [
        "WEBKIT_GST_DISABLE_GL_SINK",
        "WEBKIT_GST_DMABUF_SINK_DISABLED",
    ] {
        if std::env::var_os(key).is_none() {
            std::env::set_var(key, "1");
        }
    }

    #[cfg(target_os = "linux")]
    // The bundled libav decoder can reject valid H.264 frames in WebKit's media pipeline.
    // OpenH264 covers common 8-bit profiles while libav remains available for other formats.
    if std::env::var_os("GST_PLUGIN_FEATURE_RANK").is_none()
        && std::env::var_os("APPDIR").is_some_and(|directory| {
            std::path::PathBuf::from(directory)
                .join("usr/lib/gstreamer-1.0/libgstopenh264.so")
                .is_file()
        })
    {
        std::env::set_var("GST_PLUGIN_FEATURE_RANK", "openh264dec:257");
    }

    tauri::Builder::default()
        .setup(|tauri| {
            let root = tauri.path().app_local_data_dir()?;
            fs::create_dir_all(root.join("downloads"))?;
            for file in fs::read_dir(root.join("downloads"))? {
                let path = file?.path();
                if path.extension().is_some_and(|ext| ext == "part") {
                    let _ = fs::remove_file(path);
                }
            }
            let mut config = match fs::read(root.join("profiles.json")) {
                Ok(bytes) => serde_json::from_slice::<Config>(&bytes)?,
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => Config::default(),
                Err(e) => return Err(e.into()),
            };
            for profile in &mut config.profiles {
                profile.preferences = profile.preferences.clone().normalized();
            }
            let device_path = root.join("device");
            let device = match fs::read_to_string(&device_path) {
                Ok(id) => id,
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
                    let id = Uuid::new_v4().simple().to_string();
                    fs::write(device_path, &id)?;
                    id
                }
                Err(e) => return Err(e.into()),
            };
            let listener = std::net::TcpListener::bind(("127.0.0.1", 0))?;
            listener.set_nonblocking(true)?;
            let key = Uuid::new_v4().simple().to_string();
            let restore_fullscreen = config.fullscreen;
            let app = App {
                seerr_reads: Arc::default(),
                client: reqwest::Client::builder()
                    .connect_timeout(Duration::from_secs(8))
                    .read_timeout(Duration::from_secs(25))
                    .redirect(reqwest::redirect::Policy::none())
                    .build()?,
                root,
                device,
                proxy: format!("http://{}/{key}", listener.local_addr()?),
                config: Arc::new(Mutex::new(config)),
                fullscreen_guard: Arc::new(Mutex::new(
                    Instant::now()
                        + Duration::from_millis(if restore_fullscreen { 2000 } else { 800 }),
                )),
                quick: Arc::new(Mutex::new(HashMap::new())),
                transfers: Arc::new(Mutex::new(HashMap::new())),
            };
            let router = media::proxy(app.clone(), &key);
            tauri::async_runtime::spawn(async move {
                let listener =
                    tokio::net::TcpListener::from_std(listener).expect("loopback listener");
                if let Err(e) = axum::serve(listener, router).await {
                    eprintln!("Media bridge stopped: {e}");
                }
            });
            tauri.manage(app);
            if restore_fullscreen {
                if let Some(window) = tauri.get_webview_window("main") {
                    let _ = window.set_fullscreen(true);
                }
            }
            Ok(())
        })
        .on_window_event(|window, event| {
            if matches!(
                event,
                tauri::WindowEvent::CloseRequested { .. } | tauri::WindowEvent::Resized(_)
            ) {
                let app = window.state::<App>();
                let guard = *app.fullscreen_guard.lock().unwrap();
                if Instant::now() < guard {
                    return;
                }
                if let Ok(fullscreen) = window.is_fullscreen() {
                    let changed = app.config.lock().unwrap().fullscreen != fullscreen;
                    if changed {
                        let _ = app.edit(|c| {
                            c.fullscreen = fullscreen;
                            Ok(())
                        });
                    }
                }
            }
        })
        .invoke_handler(tauri::generate_handler![
            api::session,
            api::set_fullscreen,
            api::sign_in,
            api::start_quick_connect,
            api::poll_quick_connect,
            api::cancel_quick_connect,
            api::select_profile,
            api::remove_profile,
            api::save_preferences,
            api::home,
            api::browse,
            api::details,
            api::next_episode,
            api::item_action,
            api::scan_library,
            api::playback,
            api::report,
            seerr::seerr_connection,
            seerr::seerr_connect,
            seerr::seerr_configure,
            seerr::seerr_disconnect,
            seerr::seerr_browse,
            seerr::seerr_title,
            seerr::seerr_match,
            seerr::seerr_details,
            seerr::seerr_filter_options,
            seerr::seerr_open_link,
            seerr::seerr_quality,
            seerr::seerr_request,
            seerr::seerr_requests,
            media::downloads,
            media::download,
            media::remove_download,
            media::offline_playback,
        ])
        .run(tauri::generate_context!())
        .expect("could not start Findroid");
}
