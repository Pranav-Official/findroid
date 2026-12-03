use reqwest::{Client, Url};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::{
    path::PathBuf,
    sync::{Arc, Mutex},
    time::Instant,
};
use tokio::sync::watch;

pub type Result<T> = std::result::Result<T, String>;

#[derive(Clone)]
pub struct App {
    pub client: Client,
    pub seerr_reads: Arc<crate::seerr::ReadCache>,
    pub root: PathBuf,
    pub device: String,
    pub proxy: String,
    pub config: Arc<Mutex<Config>>,
    pub fullscreen_guard: Arc<Mutex<Instant>>,
    pub gamepad: crate::gamepad::GamepadRuntime,
    pub connect_notify: Arc<tokio::sync::Notify>,
    pub quick: Arc<Mutex<std::collections::HashMap<String, QuickConnect>>>,
    pub transfers: Arc<Mutex<std::collections::HashMap<String, Transfer>>>,
}

#[derive(Clone)]
pub struct QuickConnect {
    pub server: String,
    pub server_name: String,
    pub secret: String,
    pub expires: std::time::Instant,
}

pub struct Transfer {
    pub received: u64,
    pub total: Option<u64>,
    pub cancel: watch::Sender<bool>,
}

#[derive(Clone, Default, Deserialize, Serialize)]
#[serde(default)]
pub struct Config {
    pub profiles: Vec<Profile>,
    pub active: Option<String>,
    pub fullscreen: bool,
}

#[derive(Clone, Deserialize, Serialize)]
pub struct Profile {
    pub id: String,
    pub server: String,
    pub server_name: String,
    pub user: String,
    pub user_id: String,
    pub token: String,
    pub admin: bool,
    #[serde(default)]
    pub seerr: Option<crate::seerr::Connection>,
    #[serde(default)]
    pub preferences: Preferences,
    #[serde(default)]
    pub later: Vec<Value>,
    #[serde(default)]
    pub downloads: Vec<Download>,
}

pub const MIN_UI_SCALE: u8 = 1;
pub const DEFAULT_UI_SCALE: u8 = 3;
pub const MAX_UI_SCALE: u8 = 5;
pub const DEFAULT_COLOR_THEME: &str = "findroid";

const VALID_COLOR_THEMES: [&str; 10] = [
    "findroid",
    "netflix",
    "hulu",
    "crunchyroll",
    "prime",
    "disney",
    "max",
    "appletv",
    "mubi",
    "sakura",
];

fn default_true() -> bool {
    true
}

fn default_color_theme() -> String {
    DEFAULT_COLOR_THEME.to_string()
}

#[derive(Clone, Deserialize, Serialize)]
#[serde(default)]
pub struct Preferences {
    pub rows: Vec<String>,
    pub hidden_rows: Vec<String>,
    pub subtitles: Subtitles,
    pub quality: u32,
    pub skip_intro: bool,
    pub ui_scale: u8,
    #[serde(default = "default_color_theme")]
    pub color_theme: String,
    #[serde(default = "default_true")]
    pub gamepad_enabled: bool,
    #[serde(default)]
    pub gamepad_prompts: crate::gamepad::ControllerPromptPreference,
    #[serde(default = "default_true")]
    pub gamepad_hints: bool,
}

impl Preferences {
    pub fn normalized(mut self) -> Self {
        self.ui_scale = self.ui_scale.clamp(MIN_UI_SCALE, MAX_UI_SCALE);
        let lower = self.color_theme.trim().to_ascii_lowercase();
        self.color_theme = if VALID_COLOR_THEMES.contains(&lower.as_str()) {
            lower
        } else {
            DEFAULT_COLOR_THEME.to_string()
        };
        self
    }
}

impl Default for Preferences {
    fn default() -> Self {
        Self {
            rows: ["Continue Watching", "Next Up", "Watch Later", "Latest"]
                .into_iter()
                .map(String::from)
                .collect(),
            hidden_rows: Vec::new(),
            subtitles: Subtitles::default(),
            quality: 0,
            skip_intro: false,
            ui_scale: DEFAULT_UI_SCALE,
            color_theme: DEFAULT_COLOR_THEME.to_string(),
            gamepad_enabled: true,
            gamepad_prompts: crate::gamepad::ControllerPromptPreference::Auto,
            gamepad_hints: true,
        }
    }
}

#[derive(Clone, Deserialize, Serialize)]
#[serde(default)]
pub struct Subtitles {
    pub font: String,
    pub size: u16,
    pub color: String,
    pub opacity: u8,
    pub background: String,
    pub background_opacity: u8,
    pub stroke: String,
    pub width: u8,
}

impl Default for Subtitles {
    fn default() -> Self {
        Self {
            font: "sans-serif".into(),
            size: 100,
            color: "#ffffff".into(),
            opacity: 100,
            background: "#000000".into(),
            background_opacity: 65,
            stroke: "#000000".into(),
            width: 1,
        }
    }
}

#[derive(Clone, Deserialize, Serialize)]
pub struct Download {
    pub item: Value,
    pub bytes: u64,
    pub position: f64,
}

impl App {
    pub fn profile(&self) -> Result<Profile> {
        let c = self.config.lock().unwrap();
        c.profiles
            .iter()
            .find(|p| Some(&p.id) == c.active.as_ref())
            .cloned()
            .ok_or_else(|| "Connect a Jellyfin account first.".into())
    }

    pub fn profile_by_id(&self, id: &str) -> Option<Profile> {
        self.config
            .lock()
            .unwrap()
            .profiles
            .iter()
            .find(|p| p.id == id)
            .cloned()
    }

    pub fn edit<T>(&self, action: impl FnOnce(&mut Config) -> Result<T>) -> Result<T> {
        let mut current = self.config.lock().unwrap();
        let mut next = current.clone();
        let result = action(&mut next)?;
        let mut file = tempfile::NamedTempFile::new_in(&self.root).map_err(storage_error)?;
        serde_json::to_writer(file.as_file_mut(), &next).map_err(|e| e.to_string())?;
        file.as_file().sync_all().map_err(storage_error)?;
        file.persist(self.root.join("profiles.json"))
            .map_err(|e| storage_error(e.error))?;
        *current = next;
        Ok(result)
    }

    pub fn edit_profile<T>(
        &self,
        id: &str,
        action: impl FnOnce(&mut Profile) -> Result<T>,
    ) -> Result<T> {
        self.edit(|c| {
            let p = c
                .profiles
                .iter_mut()
                .find(|p| p.id == id)
                .ok_or_else(|| "The profile was removed.".to_string())?;
            action(p)
        })
    }

    pub fn local_file(&self, profile: &str, id: &str) -> PathBuf {
        self.root
            .join("downloads")
            .join(format!("{profile}-{id}.media"))
    }

    pub fn media_url(&self, p: &Profile, path: &str) -> String {
        format!(
            "{}/server/{}/{}",
            self.proxy,
            p.id,
            path.trim_start_matches('/')
        )
    }

    pub fn offline_url(&self, p: &Profile, id: &str) -> String {
        format!("{}/offline/{}/{id}", self.proxy, p.id)
    }

    pub fn auth(&self, token: Option<&str>) -> String {
        let mut auth = format!(
            r#"MediaBrowser Client="Findroid", Device="Desktop", DeviceId="{}", Version="{}""#,
            self.device,
            env!("CARGO_PKG_VERSION")
        );
        if let Some(token) = token {
            auth.push_str(&format!(r#", Token="{token}""#));
        }
        auth
    }
}

pub fn item_id(item: &Value) -> Result<&str> {
    let value = item["Id"].as_str().unwrap_or_default();
    validate_id(value)?;
    Ok(value)
}

pub fn validate_id(value: &str) -> Result<()> {
    if value.is_empty()
        || value.len() > 100
        || !value
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
    {
        return Err("Invalid media identifier.".into());
    }
    Ok(())
}

pub fn storage_error(e: std::io::Error) -> String {
    format!("Could not access Findroid storage. {e}")
}

pub fn server_url(input: &str) -> Result<Url> {
    let input = input.trim();
    let normalized = if input.contains("://") {
        input.to_string()
    } else {
        format!("http://{input}")
    };
    let mut url = Url::parse(&normalized).map_err(|_| "Enter a valid Jellyfin server address.")?;
    if !matches!(url.scheme(), "http" | "https")
        || url.host().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
        || url.query().is_some()
        || url.fragment().is_some()
    {
        return Err(
            "Use an HTTP or HTTPS server address, including its base path if needed.".into(),
        );
    }
    let path = format!("{}/", url.path().trim_end_matches('/'));
    url.set_path(&path);
    Ok(url)
}

pub fn server_path(server: &str, path: &str) -> Result<Url> {
    let base = Url::parse(server).map_err(|_| "Invalid server address.")?;
    let relative = path.trim_start_matches('/');
    let url = base
        .join(relative)
        .map_err(|_| "Invalid Jellyfin endpoint.")?;
    if url.origin() != base.origin() || !url.path().starts_with(base.path()) {
        return Err("Jellyfin returned a link outside its server address.".into());
    }
    Ok(url)
}

pub fn media_path(server: &str, path: &str) -> Option<String> {
    let base = Url::parse(server).ok()?;
    let path =
        if path.starts_with("http://") || path.starts_with("https://") || path.starts_with("//") {
            let url = base.join(path).ok()?;
            if url.origin() != base.origin() {
                return None;
            }
            let relative = url.path().strip_prefix(base.path())?;
            format!(
                "{}{}",
                relative,
                url.query().map(|q| format!("?{q}")).unwrap_or_default()
            )
        } else {
            let path = path.trim_start_matches('/');
            path.strip_prefix(base.path().trim_start_matches('/'))
                .unwrap_or(path)
                .into()
        };
    server_path(server, &path).ok()?;
    Some(path)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn media_urls_keep_reverse_proxy_prefix() {
        let base = server_url("https://media.example/jellyfin").unwrap();
        let same = "https://media.example/jellyfin/videos/123/main.m3u8?x=1";
        for input in [
            same,
            "/jellyfin/videos/123/main.m3u8?x=1",
            "/videos/123/main.m3u8?x=1",
        ] {
            let path = media_path(base.as_str(), input).unwrap();
            assert_eq!(server_path(base.as_str(), &path).unwrap().as_str(), same);
        }
    }

    #[test]
    fn media_urls_cannot_change_host_or_escape_base_path() {
        let base = "https://media.example/jellyfin/";
        assert!(media_path(base, "https://other.example/jellyfin/videos/123").is_none());
        assert!(media_path(base, "https://media.example/videos/123").is_none());
        assert!(server_path(base, "../videos/123").is_err());
    }

    #[test]
    fn ui_scale_defaults_and_clamps_to_five_levels() {
        let legacy: Preferences = serde_json::from_str(r#"{"quality":8}"#).unwrap();
        assert_eq!(legacy.ui_scale, DEFAULT_UI_SCALE);

        let too_low = Preferences {
            ui_scale: 0,
            ..Preferences::default()
        }
        .normalized();
        assert_eq!(too_low.ui_scale, MIN_UI_SCALE);

        let too_high = Preferences {
            ui_scale: 99,
            ..Preferences::default()
        }
        .normalized();
        assert_eq!(too_high.ui_scale, MAX_UI_SCALE);

        for level in MIN_UI_SCALE..=MAX_UI_SCALE {
            let encoded = serde_json::to_string(&Preferences {
                ui_scale: level,
                ..Preferences::default()
            })
            .unwrap();
            let decoded: Preferences = serde_json::from_str(&encoded).unwrap();
            assert_eq!(decoded.normalized().ui_scale, level);
        }
    }

    #[test]
    fn fullscreen_defaults_to_false_and_round_trips() {
        let legacy: Config = serde_json::from_str(r#"{"profiles":[],"active":null}"#).unwrap();
        assert!(!legacy.fullscreen);

        let saved = serde_json::to_string(&Config {
            fullscreen: true,
            ..Config::default()
        })
        .unwrap();
        let restored: Config = serde_json::from_str(&saved).unwrap();
        assert!(restored.fullscreen);
    }

    #[test]
    fn gamepad_preferences_default_enabled_and_round_trip() {
        let legacy: Preferences = serde_json::from_str(r#"{"quality":8}"#).unwrap();
        assert!(legacy.gamepad_enabled);
        assert!(legacy.gamepad_hints);
        assert_eq!(
            legacy.gamepad_prompts,
            crate::gamepad::ControllerPromptPreference::Auto
        );

        let custom = Preferences {
            gamepad_enabled: false,
            gamepad_hints: false,
            gamepad_prompts: crate::gamepad::ControllerPromptPreference::Playstation,
            ..Preferences::default()
        };
        let encoded = serde_json::to_string(&custom).unwrap();
        let decoded: Preferences = serde_json::from_str(&encoded).unwrap();
        assert!(!decoded.gamepad_enabled);
        assert!(!decoded.gamepad_hints);
        assert_eq!(
            decoded.gamepad_prompts,
            crate::gamepad::ControllerPromptPreference::Playstation
        );
    }
}
