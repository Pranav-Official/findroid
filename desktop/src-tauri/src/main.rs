#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod api;
mod connect;
mod gamepad;
mod media;
mod pairing;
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

#[cfg(target_os = "linux")]
fn resolve_appimage_gst_helper(appdir: &std::path::Path, binary: &str) -> Option<std::path::PathBuf> {
    [
        appdir
            .join("usr/lib/gstreamer1.0/gstreamer-1.0")
            .join(binary),
        appdir.join("usr/lib/gstreamer-1.0").join(binary),
        appdir.join("usr/libexec/gstreamer-1.0").join(binary),
    ]
    .into_iter()
    .find(|candidate| candidate.is_file())
}

#[cfg(target_os = "linux")]
fn configure_linux_media_env() {
    // Avoid GPU buffer interchange for video on Linux. Some WebKitGTK and driver
    // combinations render those frames as green even while decoding audio correctly.
    for key in [
        "WEBKIT_GST_DISABLE_GL_SINK",
        "WEBKIT_GST_DMABUF_SINK_DISABLED",
    ] {
        if std::env::var_os(key).is_none() {
            std::env::set_var(key, "1");
        }
    }

    let Some(appdir_os) = std::env::var_os("APPDIR") else {
        return;
    };
    let appdir = std::path::PathBuf::from(&appdir_os);

    // Ensure GStreamer always resolves a real external plugin scanner inside the AppImage.
    // On non-Debian build hosts (e.g. Arch), linuxdeploy-plugin-gstreamer's hook can point
    // GST_PLUGIN_SCANNER_1_0 at a Debian multiarch path that doesn't exist, forcing
    // in-process plugin scanning inside WebKitWebProcess.
    let scanner_missing = std::env::var_os("GST_PLUGIN_SCANNER_1_0")
        .map(std::path::PathBuf::from)
        .is_none_or(|path| !path.is_file());
    if scanner_missing {
        if let Some(scanner) = resolve_appimage_gst_helper(&appdir, "gst-plugin-scanner") {
            std::env::set_var("GST_PLUGIN_SCANNER_1_0", &scanner);
            std::env::set_var("GST_PLUGIN_SCANNER", &scanner);
        }
    }

    let ptp_missing = std::env::var_os("GST_PTP_HELPER_1_0")
        .map(std::path::PathBuf::from)
        .is_none_or(|path| !path.is_file());
    if ptp_missing {
        if let Some(ptp) = resolve_appimage_gst_helper(&appdir, "gst-ptp-helper") {
            std::env::set_var("GST_PTP_HELPER_1_0", &ptp);
        }
    }

    // AppRun unconditionally exports PYTHONHOME/PYTHONPATH pointing inside APPDIR even when
    // no Python stdlib is bundled. Clear them so embedded Python plugins can't abort WebKit.
    for key in ["PYTHONHOME", "PYTHONPATH"] {
        if let Some(val) = std::env::var_os(key) {
            let points_into_appdir = std::env::split_paths(&val)
                .any(|entry| !entry.as_os_str().is_empty() && entry.starts_with(&appdir));
            if points_into_appdir {
                std::env::remove_var(key);
            }
        }
    }

    // The bundled libav decoder can reject valid H.264 frames in WebKit's media pipeline.
    // OpenH264 covers common 8-bit profiles while libav remains available for other formats.
    if std::env::var_os("GST_PLUGIN_FEATURE_RANK").is_none()
        && appdir
            .join("usr/lib/gstreamer-1.0/libgstopenh264.so")
            .is_file()
    {
        std::env::set_var("GST_PLUGIN_FEATURE_RANK", "openh264dec:257");
    }
}

fn main() {
    #[cfg(target_os = "linux")]
    configure_linux_media_env();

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
            let initial_gamepad_enabled = config
                .profiles
                .iter()
                .find(|p| Some(&p.id) == config.active.as_ref())
                .map(|p| p.preferences.gamepad_enabled)
                .unwrap_or(true);
            let gamepad_runtime = gamepad::GamepadRuntime::new(initial_gamepad_enabled);
            let connect_notify = Arc::new(tokio::sync::Notify::new());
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
                gamepad: gamepad_runtime.clone(),
                connect_notify: connect_notify.clone(),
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
            gamepad::spawn(tauri.handle().clone(), gamepad_runtime);
            connect::spawn(tauri.handle().clone(), app.clone(), connect_notify);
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
            api::gamepad_status,
            api::sign_in,
            api::start_quick_connect,
            api::poll_quick_connect,
            api::cancel_quick_connect,
            api::select_profile,
            api::remove_profile,
            api::save_preferences,
            api::home,
            api::browse,
            api::library_shelves,
            api::details,
            api::next_episode,
            api::item_action,
            api::scan_library,
            api::list_collections,
            api::create_collection,
            api::add_to_collection,
            api::remove_from_collection,
            api::delete_collection,
            api::playback,
            api::report,
            connect::connect_devices,
            connect::connect_handoff,
            connect::connect_playstate,
            connect::connect_command,
            pairing::create_pairing_qr,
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

#[cfg(all(test, target_os = "linux"))]
mod tests {
    use super::*;

    #[test]
    fn resolves_gstreamer_helper_across_appimage_layouts() {
        let dir = tempfile::tempdir().unwrap();
        assert!(resolve_appimage_gst_helper(dir.path(), "gst-plugin-scanner").is_none());

        let arch_path = dir.path().join("usr/lib/gstreamer-1.0/gst-plugin-scanner");
        fs::create_dir_all(arch_path.parent().unwrap()).unwrap();
        fs::write(&arch_path, b"").unwrap();
        assert_eq!(
            resolve_appimage_gst_helper(dir.path(), "gst-plugin-scanner").as_deref(),
            Some(arch_path.as_path())
        );

        let debian_path = dir
            .path()
            .join("usr/lib/gstreamer1.0/gstreamer-1.0/gst-plugin-scanner");
        fs::create_dir_all(debian_path.parent().unwrap()).unwrap();
        fs::write(&debian_path, b"").unwrap();
        assert_eq!(
            resolve_appimage_gst_helper(dir.path(), "gst-plugin-scanner").as_deref(),
            Some(debian_path.as_path())
        );
    }
}
