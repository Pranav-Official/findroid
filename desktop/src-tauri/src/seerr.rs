use crate::state::{server_path, server_url, App, Result};
use futures_util::{stream, StreamExt};
use percent_encoding::{utf8_percent_encode, NON_ALPHANUMERIC};
use reqwest::{header, Method, RequestBuilder, Response};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::{
    collections::{BTreeMap, VecDeque},
    sync::{Arc, Mutex},
    time::{Duration, Instant},
};
use tauri::State;
use tokio::sync::OnceCell;

#[derive(Clone, Deserialize, Serialize)]
pub struct Connection {
    address: String,
    cookies: BTreeMap<String, String>,
    user_id: u64,
    name: String,
    partial: bool,
    #[serde(default)]
    specials: bool,
    #[serde(default)]
    follow_jellyfin: bool,
    #[serde(default = "default_port")]
    port: u16,
}

fn default_port() -> u16 {
    5055
}

fn shared_address(server: &str, port: u16) -> Result<String> {
    if port == 0 {
        return Err("Enter a port from 1 to 65535.".into());
    }
    let mut url = server_url(server)?;
    url.set_port(Some(port))
        .map_err(|_| "Invalid Seerr port.")?;
    url.set_path("/");
    Ok(url.to_string())
}

impl Connection {
    fn summary(&self) -> Value {
        json!({"address":self.address,"name":self.name,"partial":self.partial,"specials":self.specials,"followJellyfin":self.follow_jellyfin,"port":self.port})
    }

    pub(crate) fn pairing_payload(&self) -> Value {
        json!({
            "url": self.address,
            "n": self.name,
            "id": self.user_id,
            "p": self.partial,
            "sp": self.specials,
            "fj": self.follow_jellyfin,
            "pt": self.port,
            "c": self.cookies,
        })
    }

    pub(crate) fn pairing_label(&self) -> (&str, &str) {
        (self.name.as_str(), self.address.as_str())
    }
}

fn absorb(response: &Response, cookies: &mut BTreeMap<String, String>) {
    for value in response.headers().get_all(header::SET_COOKIE) {
        let Some((key, value)) = value
            .to_str()
            .ok()
            .and_then(|v| v.split(';').next())
            .and_then(|pair| pair.split_once('='))
        else {
            continue;
        };
        if matches!(key, "connect.sid" | "_csrf" | "XSRF-TOKEN") {
            if value.is_empty() {
                cookies.remove(key);
            } else {
                cookies.insert(key.into(), value.into());
            }
        }
    }
}

fn request(
    app: &App,
    address: &str,
    cookies: &BTreeMap<String, String>,
    method: Method,
    route: &str,
) -> Result<RequestBuilder> {
    let url = server_path(address, &format!("api/v1/{route}"))?;
    let mut request = app
        .client
        .request(method, url)
        .header(header::ACCEPT, "application/json");
    if !cookies.is_empty() {
        let cookie = cookies
            .iter()
            .map(|(name, value)| format!("{name}={value}"))
            .collect::<Vec<_>>()
            .join("; ");
        request = request.header(header::COOKIE, cookie);
    }
    if let Some(token) = cookies.get("XSRF-TOKEN") {
        request = request.header("X-XSRF-TOKEN", token);
    }
    Ok(request)
}

async fn send(request: RequestBuilder, signing_in: bool) -> Result<Response> {
    let response = request
        .send()
        .await
        .map_err(|_| "Could not reach Seerr. Check its address and connection.")?;
    checked(response, signing_in).await
}

async fn checked(response: Response, signing_in: bool) -> Result<Response> {
    let status = response.status().as_u16();
    match status {
        200..=201 | 203..=299 => Ok(response),
        401 if signing_in => {
            Err("Seerr rejected the sign-in. Check your account and password.".into())
        }
        401 => Err("Your Seerr session expired. Sign in again from Connection.".into()),
        403 if signing_in => Err("This account cannot sign in to Seerr.".into()),
        202 | 400 | 403 | 409 | 429 => {
            let body: Value = response.json().await.unwrap_or_default();
            let message = body["message"]
                .as_str()
                .or(body["error"].as_str())
                .filter(|s| !s.trim().is_empty() && s.len() < 320);
            Err(message.map(str::to_owned).unwrap_or_else(|| match status {
                202 => "There are no seasons available to request.".into(),
                403 => "Seerr denied this action. Check your account permissions.".into(),
                _ => format!("Seerr returned HTTP {status}."),
            }))
        }
        _ => Err(format!(
            "Seerr returned HTTP {status}. Check its connection to Jellyfin and request services."
        )),
    }
}

async fn read(response: Response) -> Result<Value> {
    response
        .json()
        .await
        .map_err(|_| "Seerr returned an unreadable response.".into())
}

fn query_path(path: &str, pairs: &[(&str, &str)]) -> String {
    if pairs.is_empty() {
        return path.to_owned();
    }
    // Seerr rejects unescaped reserved characters, including form-encoded spaces (+).
    let query = pairs
        .iter()
        .map(|(key, value)| {
            format!(
                "{}={}",
                utf8_percent_encode(key, NON_ALPHANUMERIC),
                utf8_percent_encode(value, NON_ALPHANUMERIC)
            )
        })
        .collect::<Vec<_>>()
        .join("&");
    format!("{path}?{query}")
}

fn empty_search(route: &str, value: &Value) -> bool {
    matches!(
        route.split('?').next(),
        Some("search" | "search/keyword" | "search/company")
    ) && value["results"].as_array().is_some_and(Vec::is_empty)
}

#[derive(PartialEq, Eq)]
struct ReadKey {
    address: String,
    user: u64,
    session: String,
    path: String,
}

impl ReadKey {
    fn matches(&self, connection: &Connection) -> bool {
        self.address == connection.address
            && self.user == connection.user_id
            && Some(&self.session) == connection.cookies.get("connect.sid")
    }
}

type SavedRead = Arc<OnceCell<(Instant, Result<Value>)>>;

#[derive(Default)]
pub struct ReadCache(Mutex<VecDeque<(ReadKey, SavedRead)>>);

impl ReadCache {
    fn entry(&self, key: ReadKey, ttl: Duration) -> SavedRead {
        let mut reads = self.0.lock().unwrap();
        if let Some(index) = reads.iter().position(|(saved, _)| *saved == key) {
            let (key, entry) = reads.remove(index).unwrap();
            if entry.get().is_none_or(|(time, result)| {
                result
                    .as_ref()
                    .is_ok_and(|value| !empty_search(&key.path, value))
                    && time.elapsed() < ttl
            }) {
                reads.push_back((key, entry.clone()));
                return entry;
            }
        }
        if reads.len() >= 100 {
            reads.pop_front();
        }
        let entry = Arc::new(OnceCell::new());
        reads.push_back((key, entry.clone()));
        entry
    }

    fn clear(&self, connection: &Connection) {
        self.0
            .lock()
            .unwrap()
            .retain(|(key, _)| !key.matches(connection));
    }
}

async fn get(
    app: &App,
    connection: &Connection,
    path: &str,
    query: &[(&str, &str)],
) -> Result<Value> {
    let route = query_path(path, query);
    let ttl = Duration::from_secs(match path {
        "request" | "auth/me" => 30,
        _ => 120,
    });
    let Some(session) = connection.cookies.get("connect.sid") else {
        return read_with_retry(app, connection, &route).await;
    };
    let entry = app.seerr_reads.entry(
        ReadKey {
            address: connection.address.clone(),
            user: connection.user_id,
            session: session.clone(),
            path: route.clone(),
        },
        ttl,
    );
    let (_, result) = entry
        .get_or_init(|| async {
            let result = read_with_retry(app, connection, &route).await;
            (Instant::now(), result)
        })
        .await;
    result.clone()
}

async fn read_with_retry(app: &App, connection: &Connection, route: &str) -> Result<Value> {
    // A read can be repeated safely. Login and request submission use send() directly.
    let deadline = Instant::now() + Duration::from_secs(22);
    for attempt in 0..=2 {
        if attempt > 0 {
            tokio::time::sleep(Duration::from_millis(if attempt == 1 { 300 } else { 900 })).await;
        }
        let remaining = deadline.saturating_duration_since(Instant::now());
        if remaining.is_zero() {
            return Err("Seerr took too long to respond.".into());
        }
        let response = request(
            app,
            &connection.address,
            &connection.cookies,
            Method::GET,
            route,
        )?
        .timeout(remaining)
        .send()
        .await;
        let response = match response {
            Ok(response) => response,
            Err(error)
                if attempt < 2
                    && (error.is_connect() || error.is_timeout() || error.is_request()) =>
            {
                continue
            }
            Err(_) => return Err("Could not reach Seerr. Check its address and connection.".into()),
        };
        if attempt < 2 && matches!(response.status().as_u16(), 408 | 500 | 502 | 503 | 504) {
            continue;
        }
        let response = checked(response, false).await?;
        match response.bytes().await {
            Ok(bytes) => {
                let value: Value = serde_json::from_slice(&bytes)
                    .map_err(|_| "Seerr returned an unreadable response.")?;
                // Seerr reports upstream search failures as successful empty pages.
                if attempt < 2 && empty_search(route, &value) {
                    continue;
                }
                return Ok(value);
            }
            Err(error) if attempt < 2 && (error.is_timeout() || error.is_body()) => continue,
            Err(_) => {
                return Err("Could not finish reading from Seerr. Check its connection.".into())
            }
        }
    }
    unreachable!("the final read attempt must return a result")
}

fn connected(app: &App) -> Result<Connection> {
    let profile = app.profile()?;
    let mut connection = profile.seerr.ok_or("Connect to Seerr first.")?;
    if connection.follow_jellyfin {
        connection.address = shared_address(&profile.server, connection.port)?;
    }
    Ok(connection)
}

fn title_type(kind: &str, id: u64) -> Result<()> {
    if id == 0 || !matches!(kind, "movie" | "tv") {
        return Err("Invalid Seerr title.".into());
    }
    Ok(())
}

#[tauri::command]
pub fn seerr_connection(app: State<'_, App>) -> Result<Option<Value>> {
    if app.profile()?.seerr.is_none() {
        return Ok(None);
    }
    Ok(Some(connected(&app)?.summary()))
}

#[tauri::command]
pub async fn seerr_connect(
    app: State<'_, App>,
    address: String,
    account: String,
    password: String,
    local: bool,
    follow_jellyfin: bool,
    port: u16,
) -> Result<Value> {
    let profile = app.profile()?;
    let address = if follow_jellyfin {
        shared_address(&profile.server, port)?
    } else {
        server_url(&address)?.to_string()
    };
    let mut cookies = BTreeMap::new();
    let public = send(
        request(&app, &address, &cookies, Method::GET, "settings/public")?,
        true,
    )
    .await?;
    absorb(&public, &mut cookies);
    let settings = read(public).await?;
    if settings["initialized"] == false {
        return Err("Finish setting up Seerr before connecting Findroid.".into());
    }
    let (route, enabled, credentials) = if local {
        (
            "auth/local",
            "localLogin",
            json!({"email":account.trim(),"password":password}),
        )
    } else {
        (
            "auth/jellyfin",
            "mediaServerLogin",
            json!({"username":account.trim(),"password":password}),
        )
    };
    if settings[enabled] == false {
        return Err("This sign-in method is turned off on your Seerr server.".into());
    }
    let response = send(
        request(&app, &address, &cookies, Method::POST, route)?.json(&credentials),
        true,
    )
    .await?;
    absorb(&response, &mut cookies);
    let user = read(response).await?;
    let user_id = user["id"]
        .as_u64()
        .filter(|id| *id > 0)
        .ok_or("Seerr did not return a user account.")?;
    if !cookies.contains_key("connect.sid") {
        return Err(
            "Seerr did not return a session cookie. Check its HTTPS or reverse proxy setup.".into(),
        );
    }
    let connection = Connection {
        address,
        cookies,
        user_id,
        name: user["displayName"]
            .as_str()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or(account.trim())
            .into(),
        partial: settings["partialRequestsEnabled"].as_bool().unwrap_or(true),
        specials: settings["enableSpecialEpisodes"]
            .as_bool()
            .unwrap_or_default(),
        follow_jellyfin,
        port,
    };
    app.edit_profile(&profile.id, |p| {
        p.seerr = Some(connection.clone());
        Ok(())
    })?;
    if let Some(previous) = profile.seerr {
        app.seerr_reads.clear(&previous);
    }
    Ok(connection.summary())
}

#[tauri::command]
pub fn seerr_configure(
    app: State<'_, App>,
    follow_jellyfin: bool,
    port: u16,
    address: String,
) -> Result<Value> {
    let profile = app.profile()?;
    let previous = connected(&app)?;
    let mut connection = previous.clone();
    connection.address = if follow_jellyfin {
        shared_address(&profile.server, port)?
    } else {
        server_url(&address)?.to_string()
    };
    connection.follow_jellyfin = follow_jellyfin;
    connection.port = port;
    app.edit_profile(&profile.id, |p| {
        p.seerr = Some(connection.clone());
        Ok(())
    })?;
    app.seerr_reads.clear(&previous);
    Ok(connection.summary())
}

#[tauri::command]
pub async fn seerr_disconnect(app: State<'_, App>) -> Result<()> {
    let profile = app.profile()?;
    app.edit_profile(&profile.id, |p| {
        p.seerr = None;
        Ok(())
    })?;
    if let Some(connection) = profile.seerr {
        app.seerr_reads.clear(&connection);
        if let Ok(request) = request(
            &app,
            &connection.address,
            &connection.cookies,
            Method::POST,
            "auth/logout",
        ) {
            let _ = request
                .timeout(std::time::Duration::from_secs(3))
                .send()
                .await;
        }
    }
    Ok(())
}

#[tauri::command]
pub async fn seerr_browse(
    app: State<'_, App>,
    feed: String,
    query: String,
    page: u32,
    filters: Option<BTreeMap<String, String>>,
) -> Result<Value> {
    let connection = connected(&app)?;
    let query = query.trim();
    let path = if !query.is_empty() {
        "search"
    } else {
        match feed.as_str() {
            "trending" => "discover/trending",
            "movie" => "discover/movies",
            "tv" => "discover/tv",
            _ => return Err("Unknown Discover feed.".into()),
        }
    };
    let page = page.max(1).to_string();
    let filters = filters.unwrap_or_default();
    if filters.keys().any(|k| !FILTER_KEYS.contains(&k.as_str()))
        || filters.values().any(|v| v.len() > 512)
    {
        return Err("Invalid discovery filter.".into());
    }
    let mut params = vec![("page", page.as_str())];
    if query.is_empty() && matches!(feed.as_str(), "movie" | "tv") {
        params.extend(
            filters
                .iter()
                .filter(|(_, v)| !v.is_empty())
                .map(|(k, v)| (k.as_str(), v.as_str())),
        );
    }
    if !query.is_empty() {
        params.push(("query", query));
    }
    let response = get(&app, &connection, path, &params).await?;
    let results = response["results"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|item| {
            let kind = item["mediaType"].as_str().unwrap_or(&feed);
            if !matches!(kind, "movie" | "tv") || item["id"].as_u64().is_none() {
                return None;
            }
            let mut item = item.clone();
            item["mediaType"] = json!(kind);
            Some(item)
        })
        .collect::<Vec<_>>();
    Ok(json!({"results":results,"totalPages":response["totalPages"]}))
}

#[tauri::command]
pub async fn seerr_title(app: State<'_, App>, kind: String, id: u64) -> Result<Value> {
    title_type(&kind, id)?;
    let connection = connected(&app)?;
    let mut title = get(&app, &connection, &format!("{kind}/{id}"), &[]).await?;
    title["mediaType"] = json!(kind);
    Ok(title)
}

fn normalize_title(value: &str) -> String {
    value
        .chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(char::to_lowercase)
        .collect()
}

fn result_year(item: &Value) -> Option<i32> {
    item["releaseDate"]
        .as_str()
        .or(item["firstAirDate"].as_str())
        .and_then(|date| date.get(..4))
        .and_then(|year| year.parse::<i32>().ok())
}

fn pick_search_match(results: &[Value], kind: &str, name: &str, year: Option<i32>) -> Option<u64> {
    let target = normalize_title(name);
    let candidates: Vec<&Value> = results
        .iter()
        .filter(|item| {
            item["mediaType"].as_str() == Some(kind)
                && item["id"].as_u64().is_some_and(|id| id > 0)
        })
        .collect();
    if candidates.is_empty() {
        return None;
    }
    let exact_name = |item: &&Value| -> bool {
        ["title", "name", "originalTitle", "originalName"]
            .into_iter()
            .filter_map(|field| item[field].as_str())
            .any(|candidate| !target.is_empty() && normalize_title(candidate) == target)
    };
    let year_close = |item: &&Value| -> bool {
        match (year, result_year(item)) {
            (Some(want), Some(got)) => (want - got).abs() <= 1,
            _ => false,
        }
    };
    candidates
        .iter()
        .find(|item| exact_name(item) && year_close(item))
        .or_else(|| candidates.iter().find(|item| exact_name(item)))
        .or_else(|| candidates.iter().find(|item| year_close(item)))
        .or_else(|| candidates.first())
        .and_then(|item| item["id"].as_u64())
}

#[tauri::command]
pub async fn seerr_match(
    app: State<'_, App>,
    kind: String,
    tmdb_id: Option<u64>,
    name: String,
    year: Option<i32>,
) -> Result<Option<Value>> {
    if !matches!(kind.as_str(), "movie" | "tv") {
        return Err("Invalid Seerr title.".into());
    }
    if app.profile()?.seerr.is_none() {
        return Ok(None);
    }
    let connection = connected(&app)?;
    let matched_id = if let Some(id) = tmdb_id.filter(|id| *id > 0) {
        Some(id)
    } else {
        let query = name.trim();
        if query.is_empty() {
            None
        } else {
            let response =
                get(&app, &connection, "search", &[("page", "1"), ("query", query)]).await?;
            let results = response["results"].as_array().cloned().unwrap_or_default();
            pick_search_match(&results, &kind, query, year)
        }
    };
    let Some(id) = matched_id else {
        return Ok(None);
    };
    let mut title = get(&app, &connection, &format!("{kind}/{id}"), &[]).await?;
    title["mediaType"] = json!(kind);
    Ok(Some(json!({
        "connection": connection.summary(),
        "title": title,
    })))
}

const FILTER_KEYS: &[&str] = &[
    "sortBy",
    "primaryReleaseDateGte",
    "primaryReleaseDateLte",
    "firstAirDateGte",
    "firstAirDateLte",
    "genre",
    "status",
    "keywords",
    "excludeKeywords",
    "language",
    "certification",
    "certificationCountry",
    "certificationGte",
    "certificationLte",
    "withRuntimeGte",
    "withRuntimeLte",
    "voteAverageGte",
    "voteAverageLte",
    "voteCountGte",
    "voteCountLte",
    "watchRegion",
    "watchProviders",
    "studio",
    "network",
];

#[tauri::command]
pub async fn seerr_filter_options(
    app: State<'_, App>,
    kind: String,
    section: String,
    query: Option<String>,
    region: Option<String>,
) -> Result<Value> {
    title_type(&kind, 1)?;
    let path = match section.as_str() {
        "genres" => format!("genres/{kind}"),
        "certifications" => format!("certifications/{kind}"),
        "languages" | "regions" => {
            if section == "regions" {
                "watchproviders/regions".into()
            } else {
                "languages".into()
            }
        }
        "providers" => format!(
            "watchproviders/{}",
            if kind == "movie" { "movies" } else { "tv" }
        ),
        "keywords" => "search/keyword".into(),
        "company" => "search/company".into(),
        _ => return Err("Unsupported filter options.".into()),
    };
    let query = query.unwrap_or_default();
    let region = region.unwrap_or_else(|| "US".into());
    let params = match section.as_str() {
        "keywords" | "company" => vec![("query", query.as_str())],
        "providers" => vec![("watchRegion", region.as_str())],
        _ => vec![],
    };
    get(&app, &connected(&app)?, &path, &params).await
}

// Keep supplemental browsing inside Seerr's read cache and retry policy.
fn detail_path(kind: &str, id: u64, section: &str, number: Option<u32>) -> Result<String> {
    title_type(kind, id)?;
    Ok(match section {
        "recommendations" | "similar" => format!("{kind}/{id}/{section}"),
        "ratings" if kind == "movie" => format!("movie/{id}/ratingscombined"),
        "ratings" => format!("tv/{id}/ratings"),
        "person" => format!("person/{id}"),
        "credits" => format!("person/{id}/combined_credits"),
        "collection" => format!("collection/{id}"),
        "season" if kind == "tv" => format!("tv/{id}/season/{}", number.ok_or("Choose a season.")?),
        _ => return Err("Unsupported detail section.".into()),
    })
}

#[tauri::command]
pub async fn seerr_details(
    app: State<'_, App>,
    kind: String,
    id: u64,
    section: String,
    number: Option<u32>,
    page: Option<u32>,
) -> Result<Value> {
    let path = detail_path(&kind, id, &section, number)?;
    let connection = connected(&app)?;
    let page_value = page.unwrap_or(1).max(1).to_string();
    let query = if matches!(section.as_str(), "recommendations" | "similar") {
        vec![("page", page_value.as_str())]
    } else {
        vec![]
    };
    match get(&app, &connection, &path, &query).await {
        Err(error) if section == "ratings" && error.contains("HTTP 404.") => Ok(json!({})),
        result => result,
    }
}

#[tauri::command]
pub fn seerr_open_link(url: String) -> Result<()> {
    let parsed = reqwest::Url::parse(&url).map_err(|_| "Invalid link.")?;
    if !matches!(parsed.scheme(), "http" | "https")
        || parsed.host_str().is_none()
        || !parsed.username().is_empty()
        || parsed.password().is_some()
    {
        return Err("Only web links can be opened.".into());
    }
    std::process::Command::new("xdg-open")
        .arg(parsed.as_str())
        .spawn()
        .map_err(|_| "Could not open your browser.".to_string())?;
    Ok(())
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct QualityChoice {
    server_id: u64,
    profile_id: u64,
}

#[tauri::command]
pub async fn seerr_quality(
    app: State<'_, App>,
    kind: String,
    id: u64,
    anime: bool,
) -> Result<Option<Value>> {
    title_type(&kind, id)?;
    let connection = connected(&app)?;
    let user = get(&app, &connection, "auth/me", &[]).await?;
    // ADMIN, MANAGE_REQUESTS, and REQUEST_ADVANCED match Seerr's request form.
    const ADVANCED_REQUEST_PERMISSIONS: u64 = 2 | 16 | 8192;
    if user["permissions"].as_u64().unwrap_or_default() & ADVANCED_REQUEST_PERMISSIONS == 0 {
        return Ok(None);
    }

    let service = if kind == "movie" {
        "service/radarr"
    } else {
        "service/sonarr"
    };
    let servers = get(&app, &connection, service, &[]).await?;
    let Some(server_id) = servers.as_array().and_then(|list| {
        list.iter()
            .filter(|server| server["is4k"] == false && server["isDefault"] == true)
            .find_map(|server| server["id"].as_u64())
    }) else {
        return Ok(None);
    };
    let settings = get(&app, &connection, &format!("{service}/{server_id}"), &[]).await?;
    let profiles: Vec<Value> = settings["profiles"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|profile| {
            Some(json!({"id":profile["id"].as_u64()?, "name":profile["name"].as_str()?}))
        })
        .collect();
    if profiles.is_empty() {
        return Ok(None);
    }
    let mut default = settings["server"]["activeProfileId"].as_u64();
    if kind == "tv" && anime {
        default = settings["server"]["activeAnimeProfileId"]
            .as_u64()
            .or(default);
    }
    let preview = request(
        &app, &connection.address, &connection.cookies, Method::POST, "overrideRule/advancedRequest",
    )?.timeout(std::time::Duration::from_secs(4))
        .json(&json!({"mediaType":kind,"tmdbId":id,"is4k":false,"serviceId":server_id,"requestUser":connection.user_id}));
    if let Ok(response) = send(preview, false).await {
        if let Ok(rules) = read(response).await {
            default = rules["profileId"].as_u64().or(default);
        }
    }
    Ok(Some(
        json!({"serverId":server_id,"defaultProfileId":default,"profiles":profiles}),
    ))
}

#[tauri::command]
pub async fn seerr_request(
    app: State<'_, App>,
    kind: String,
    id: u64,
    seasons: Vec<u32>,
    quality: Option<QualityChoice>,
) -> Result<Value> {
    title_type(&kind, id)?;
    let connection = connected(&app)?;
    let mut body = json!({"mediaType":kind,"mediaId":id});
    if let Some(quality) = quality {
        body["serverId"] = json!(quality.server_id);
        body["profileId"] = json!(quality.profile_id);
        body["is4k"] = json!(false);
    }
    if kind == "tv" {
        if connection.partial && seasons.is_empty() {
            return Err("Select at least one season.".into());
        }
        body["seasons"] = if connection.partial {
            json!(seasons)
        } else {
            json!("all")
        };
    }
    let response = send(
        request(
            &app,
            &connection.address,
            &connection.cookies,
            Method::POST,
            "request",
        )?
        .json(&body),
        false,
    )
    .await;
    // A failed response can still follow a successful creation on the server.
    app.seerr_reads.clear(&connection);
    let receipt = read(response?).await?;
    if receipt["id"].as_u64().is_none() {
        return Err(
            "Seerr did not confirm this request. Check My requests before retrying.".into(),
        );
    }
    Ok(receipt)
}

#[tauri::command]
pub async fn seerr_requests(app: State<'_, App>, offset: u32) -> Result<Value> {
    let connection = connected(&app)?;
    let requested_by = connection.user_id.to_string();
    let offset = offset.to_string();
    let response = get(
        &app,
        &connection,
        "request",
        &[
            ("requestedBy", &requested_by),
            ("take", "15"),
            ("skip", &offset),
            ("sort", "added"),
        ],
    )
    .await?;
    let results = response["results"].as_array().cloned().unwrap_or_default();
    let length = results.len();
    let results = stream::iter(results)
        .map(|mut entry| {
            let app = &app;
            let connection = &connection;
            async move {
                if let (Some(kind), Some(id)) = (
                    entry["type"]
                        .as_str()
                        .or(entry["media"]["mediaType"].as_str()),
                    entry["media"]["tmdbId"].as_u64(),
                ) {
                    if title_type(kind, id).is_ok() {
                        if let Ok(mut title) =
                            get(app, connection, &format!("{kind}/{id}"), &[]).await
                        {
                            title["mediaType"] = json!(kind);
                            entry["titleInfo"] = title;
                        }
                    }
                }
                entry
            }
        })
        .buffered(5)
        .collect::<Vec<_>>()
        .await;
    let more = response["pageInfo"]["results"]
        .as_u64()
        .map(|total| total > offset.parse::<u64>().unwrap_or_default() + length as u64)
        .unwrap_or(length == 15);
    Ok(json!({"results":results,"more":more,"consumed":length}))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn search_cache_reuses_results_but_discards_successful_empty_pages() {
        let cache = ReadCache::default();
        let key = || ReadKey {
            address: "http://localhost:5055".into(),
            user: 1,
            session: "fixture".into(),
            path: "search?page=1&query=doraemon".into(),
        };
        let first = cache.entry(key(), Duration::from_secs(120));
        first
            .set((Instant::now(), Ok(json!({"results":[],"totalResults":0}))))
            .unwrap();
        let next = cache.entry(key(), Duration::from_secs(120));
        assert!(!Arc::ptr_eq(&first, &next));
        next.set((
            Instant::now(),
            Ok(json!({"results":[{"id":65733,"mediaType":"tv"}]})),
        ))
        .unwrap();
        assert!(Arc::ptr_eq(
            &next,
            &cache.entry(key(), Duration::from_secs(120))
        ));
        assert!(!empty_search(
            "search",
            &json!({"message":"invalid response"})
        ));
        assert!(!empty_search("request", &json!({"results":[]})));
        assert!(empty_search(
            "search/keyword?query=space",
            &json!({"results":[]})
        ));
    }

    #[test]
    fn supplemental_routes_are_allowlisted_and_keep_identifiers_numeric() {
        assert_eq!(
            detail_path("tv", 1399, "season", Some(0)).unwrap(),
            "tv/1399/season/0"
        );
        assert_eq!(
            detail_path("movie", 550, "ratings", None).unwrap(),
            "movie/550/ratingscombined"
        );
        assert_eq!(
            detail_path("movie", 287, "credits", None).unwrap(),
            "person/287/combined_credits"
        );
        assert!(detail_path("movie", 550, "season", Some(1)).is_err());
        assert!(detail_path("tv", 1399, "season", None).is_err());
        assert!(detail_path("tv", 0, "person", None).is_err());
        assert!(detail_path("tv", 1399, "../../settings", None).is_err());
        let path = query_path(
            "discover/tv",
            &[
                ("status", "0|3"),
                ("genre", "16,35"),
                ("firstAirDateGte", "2020-01-01"),
            ],
        );
        assert!(path.contains("status=0%7C3"));
        assert!(path.contains("genre=16%2C35"));
    }

    #[test]
    fn shared_hosts_keep_scheme_and_replace_service_port_and_path() {
        assert_eq!(
            shared_address("http://192.168.1.9:8096/jellyfin/", 5055).unwrap(),
            "http://192.168.1.9:5055/"
        );
        assert_eq!(
            shared_address("https://example.com/jellyfin/", 443).unwrap(),
            "https://example.com/"
        );
        assert_eq!(
            shared_address("http://[::1]:8096/", 5055).unwrap(),
            "http://[::1]:5055/"
        );
        assert!(shared_address("http://localhost:8096/", 0).is_err());
    }

    #[test]
    fn search_escapes_spaces_and_reserved_characters_without_double_encoding() {
        let path = query_path(
            "api/v1/search",
            &[("page", "2"), ("query", "Fate/stay + 夜&?")],
        );
        let url = server_path("https://example.com/seerr/", &path).unwrap();
        assert_eq!(url.path(), "/seerr/api/v1/search");
        assert_eq!(
            url.query(),
            Some("page=2&query=Fate%2Fstay%20%2B%20%E5%A4%9C%26%3F")
        );
        assert_eq!(url.query_pairs().last().unwrap().1, "Fate/stay + 夜&?");
    }

    #[test]
    fn search_match_prefers_exact_kind_title_and_release_year() {
        let results = vec![
            json!({"id": 10, "mediaType": "movie", "title": "Severance", "releaseDate": "2006-08-25"}),
            json!({"id": 95396, "mediaType": "tv", "name": "Severance", "firstAirDate": "2022-02-18"}),
            json!({"id": 77, "mediaType": "tv", "name": "Severance: Extra", "firstAirDate": "2022-03-01"}),
        ];
        assert_eq!(pick_search_match(&results, "tv", "Severance", Some(2022)), Some(95396));
        assert_eq!(pick_search_match(&results, "movie", "Severance", Some(2006)), Some(10));
        assert_eq!(pick_search_match(&results, "tv", "severance", None), Some(95396));
        assert_eq!(pick_search_match(&[], "tv", "Severance", Some(2022)), None);
    }
}
