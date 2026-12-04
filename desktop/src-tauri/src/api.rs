use crate::state::{
    item_id, media_path, server_path, server_url, validate_id, App, Preferences, Profile,
    QuickConnect, Result,
};
use reqwest::{header::AUTHORIZATION, Method, RequestBuilder, Response};
use serde_json::{json, Value};
use tauri::State;
use uuid::Uuid;

const FIELDS: &str = "Overview,Genres,ProductionYear,OfficialRating,MediaSources,People,ChildCount,ParentId,SeriesId,SeriesPrimaryImageTag,ParentBackdropItemId,ParentBackdropImageTags,ProviderIds";

const SHELF_FIELDS: &str = "Overview,Genres,Tags,ProductionLocations,DateCreated,ParentBackdropItemId,ParentBackdropImageTags";

impl App {
    pub fn request(&self, p: &Profile, method: Method, path: &str) -> Result<RequestBuilder> {
        Ok(self
            .client
            .request(method, server_path(&p.server, path)?)
            .header(AUTHORIZATION, self.auth(Some(&p.token))))
    }

    pub async fn get(&self, p: &Profile, path: &str, query: &[(&str, &str)]) -> Result<Value> {
        Ok(checked(self.request(p, Method::GET, path)?.query(query))
            .await?
            .json()
            .await
            .map_err(|_| "Jellyfin returned an unreadable response.")?)
    }

    pub fn decorate(&self, p: &Profile, mut item: Value) -> Value {
        let Ok(id) = item_id(&item).map(str::to_owned) else {
            return item;
        };
        let image = |id: &str, kind: &str, size: u32| {
            self.media_url(
                p,
                &format!("Items/{id}/Images/{kind}?maxWidth={size}&quality=88"),
            )
        };
        if item["ImageTags"]["Primary"].is_string() || item["PrimaryImageTag"].is_string() {
            item["Poster"] = json!(image(&id, "Primary", 520));
        }
        if item["BackdropImageTags"]
            .as_array()
            .is_some_and(|tags| !tags.is_empty())
        {
            item["Backdrop"] = json!(image(&id, "Backdrop/0", 1920));
            item["Frame"] = json!(image(&id, "Backdrop/0", 640));
        } else if let Some(parent) = item["ParentBackdropItemId"]
            .as_str()
            .filter(|id| validate_id(id).is_ok())
            .map(str::to_owned)
        {
            item["Backdrop"] = json!(image(&parent, "Backdrop/0", 1920));
            item["Frame"] = json!(image(&parent, "Backdrop/0", 640));
        }
        if item["ImageTags"]["Thumb"].is_string() {
            item["Frame"] = json!(image(&id, "Thumb", 640));
        }
        if let Some(people) = item["People"].as_array_mut() {
            for person in people {
                if let Ok(id) = item_id(person) {
                    if person["PrimaryImageTag"].is_string() {
                        person["Poster"] = json!(image(id, "Primary", 320));
                    }
                }
            }
        }
        item
    }

    fn list(&self, p: &Profile, value: Value) -> Vec<Value> {
        let values = if value.is_array() {
            &value
        } else {
            &value["Items"]
        };
        values
            .as_array()
            .into_iter()
            .flatten()
            .cloned()
            .map(|item| self.decorate(p, item))
            .collect()
    }
}

pub async fn checked(request: RequestBuilder) -> Result<Response> {
    let response = request.send().await.map_err(|e| {
        if e.is_timeout() {
            "Jellyfin took too long to respond.".into()
        } else {
            "Could not reach your Jellyfin server. Check its address and connection.".to_string()
        }
    })?;
    match response.status().as_u16() {
        200..=299 => Ok(response),
        401 => {
            Err("Jellyfin rejected the credentials. Sign in again if your session expired.".into())
        }
        403 => Err("Your Jellyfin account does not have permission for this action.".into()),
        status => Err(format!("Jellyfin returned HTTP {status}.")),
    }
}

#[tauri::command]
pub fn session(app: State<'_, App>) -> Value {
    let c = app.config.lock().unwrap();
    let profiles: Vec<_> = c.profiles.iter().map(|p| json!({
        "id":p.id,"server":p.server,"server_name":p.server_name,"user":p.user,"admin":p.admin
    })).collect();
    let active = c.profiles.iter().find(|p| Some(&p.id) == c.active.as_ref());
    json!({
        "active": c.active,
        "profiles": profiles,
        "preferences": active.map(|p| &p.preferences),
        "fullscreen": c.fullscreen,
    })
}

#[tauri::command]
pub fn set_fullscreen(
    app: State<'_, App>,
    window: tauri::WebviewWindow,
    fullscreen: bool,
) -> Result<bool> {
    *app.fullscreen_guard.lock().unwrap() =
        std::time::Instant::now() + std::time::Duration::from_millis(800);
    window
        .set_fullscreen(fullscreen)
        .map_err(|_| "Could not change fullscreen mode.".to_string())?;
    app.edit(|c| {
        c.fullscreen = fullscreen;
        Ok(())
    })?;
    Ok(fullscreen)
}

#[tauri::command]
pub async fn sign_in(
    app: State<'_, App>,
    address: String,
    username: String,
    password: String,
) -> Result<Value> {
    let server = server_url(&address)?.to_string();
    let server_name = server_info(&app, &server).await?;
    let data: Value = checked(
        app.client
            .post(server_path(&server, "Users/AuthenticateByName")?)
            .header(AUTHORIZATION, app.auth(None))
            .json(&json!({"Username":username.trim(),"Pw":password})),
    )
    .await?
    .json()
    .await
    .map_err(|_| "Jellyfin did not return an account.")?;
    store_account(&app, server, server_name, data)?;
    Ok(session(app))
}

async fn server_info(app: &App, server: &str) -> Result<String> {
    let info: Value = checked(app.client.get(server_path(server, "System/Info/Public")?))
        .await?
        .json()
        .await
        .map_err(|_| "This address did not return Jellyfin server information.")?;
    Ok(info["ServerName"].as_str().unwrap_or("Jellyfin").into())
}

fn store_account(app: &App, server: String, server_name: String, data: Value) -> Result<()> {
    let user_id = item_id(&data["User"])?.to_string();
    let token = data["AccessToken"]
        .as_str()
        .filter(|t| !t.is_empty())
        .ok_or("Jellyfin did not return a session token.")?
        .to_string();
    app.edit(|c| {
        let index = c
            .profiles
            .iter()
            .position(|p| p.server == server && p.user_id == user_id);
        let mut profile = index
            .map(|i| c.profiles[i].clone())
            .unwrap_or_else(|| Profile {
                id: Uuid::new_v4().simple().to_string(),
                server,
                user_id,
                token: String::new(),
                server_name: String::new(),
                user: String::new(),
                admin: false,
                seerr: None,
                preferences: Preferences::default(),
                later: Vec::new(),
                downloads: Vec::new(),
            });
        profile.server_name = server_name;
        profile.user = data["User"]["Name"]
            .as_str()
            .unwrap_or("Jellyfin user")
            .into();
        profile.token = token;
        profile.admin = data["User"]["Policy"]["IsAdministrator"]
            .as_bool()
            .unwrap_or(false);
        c.active = Some(profile.id.clone());
        if let Some(i) = index {
            c.profiles[i] = profile;
        } else {
            c.profiles.push(profile);
        }
        Ok(())
    })?;
    app.connect_notify.notify_one();
    Ok(())
}

#[tauri::command]
pub async fn start_quick_connect(app: State<'_, App>, address: String) -> Result<Value> {
    let server = server_url(&address)?.to_string();
    let server_name = server_info(&app, &server).await?;
    let enabled: bool = checked(
        app.client
            .get(server_path(&server, "QuickConnect/Enabled")?),
    )
    .await?
    .json()
    .await
    .map_err(|_| "Jellyfin returned an invalid Quick Connect status.")?;
    if !enabled {
        return Err("Quick Connect is turned off on this Jellyfin server.".into());
    }
    let result: Value = checked(
        app.client
            .post(server_path(&server, "QuickConnect/Initiate")?)
            .header(AUTHORIZATION, app.auth(None)),
    )
    .await?
    .json()
    .await
    .map_err(|_| "Jellyfin returned an invalid Quick Connect response.")?;
    let code = result["Code"]
        .as_str()
        .ok_or("Jellyfin did not return a Quick Connect code.")?;
    let secret = result["Secret"]
        .as_str()
        .ok_or("Invalid Quick Connect response.")?;
    let id = Uuid::new_v4().simple().to_string();
    let now = std::time::Instant::now();
    let mut quick = app.quick.lock().unwrap();
    quick.retain(|_, q| q.expires > now);
    quick.insert(
        id.clone(),
        QuickConnect {
            server,
            server_name,
            secret: secret.into(),
            expires: now + std::time::Duration::from_secs(300),
        },
    );
    Ok(json!({"id":id,"code":code}))
}

#[tauri::command]
pub async fn poll_quick_connect(app: State<'_, App>, id: String) -> Result<Option<Value>> {
    let request = {
        let quick = app.quick.lock().unwrap();
        quick
            .get(&id)
            .filter(|q| q.expires > std::time::Instant::now())
            .cloned()
            .ok_or("This Quick Connect code expired. Request a new one.")?
    };
    let status: Value = checked(
        app.client
            .get(server_path(&request.server, "QuickConnect/Connect")?)
            .query(&[("secret", &request.secret)]),
    )
    .await?
    .json()
    .await
    .map_err(|_| "Jellyfin returned invalid Quick Connect status.")?;
    if !status["Authenticated"].as_bool().unwrap_or(false) {
        return Ok(None);
    }
    let data: Value = checked(
        app.client
            .post(server_path(
                &request.server,
                "Users/AuthenticateWithQuickConnect",
            )?)
            .header(AUTHORIZATION, app.auth(None))
            .json(&json!({"Secret":request.secret})),
    )
    .await?
    .json()
    .await
    .map_err(|_| "Jellyfin did not return an account.")?;
    if app.quick.lock().unwrap().remove(&id).is_none() {
        return Ok(None);
    }
    store_account(&app, request.server, request.server_name, data)?;
    Ok(Some(session(app)))
}

#[tauri::command]
pub fn cancel_quick_connect(app: State<'_, App>, id: String) {
    app.quick.lock().unwrap().remove(&id);
}

#[tauri::command]
pub fn gamepad_status(app: State<'_, App>) -> crate::gamepad::GamepadStatus {
    app.gamepad.snapshot()
}

#[tauri::command]
pub fn select_profile(
    handle: tauri::AppHandle,
    app: State<'_, App>,
    id: String,
) -> Result<Value> {
    let gamepad_enabled = app.edit(|c| {
        let Some(profile) = c.profiles.iter().find(|p| p.id == id) else {
            return Err("Unknown account.".into());
        };
        let enabled = profile.preferences.gamepad_enabled;
        c.active = Some(id);
        Ok(enabled)
    })?;
    app.gamepad.set_enabled(&handle, gamepad_enabled);
    app.connect_notify.notify_one();
    Ok(session(app))
}

#[tauri::command]
pub async fn remove_profile(app: State<'_, App>, id: String) -> Result<Value> {
    let p = app.profile_by_id(&id).ok_or("Unknown account.")?;
    if app
        .transfers
        .lock()
        .unwrap()
        .keys()
        .any(|key| key.starts_with(&format!("{id}-")))
    {
        return Err("Cancel active downloads for this account first.".into());
    }
    app.edit(|c| {
        c.profiles.retain(|p| p.id != id);
        if c.active.as_ref() == Some(&id) {
            c.active = c.profiles.first().map(|p| p.id.clone());
        }
        Ok(())
    })?;
    for download in &p.downloads {
        if let Ok(item) = item_id(&download.item) {
            let _ = tokio::fs::remove_file(app.local_file(&id, item)).await;
        }
    }
    if let Ok(req) = app.request(&p, Method::POST, "Sessions/Logout") {
        let _ = req.timeout(std::time::Duration::from_secs(2)).send().await;
    }
    Ok(session(app))
}

#[tauri::command]
pub fn save_preferences(
    handle: tauri::AppHandle,
    app: State<'_, App>,
    preferences: Preferences,
) -> Result<()> {
    let preferences = preferences.normalized();
    let gamepad_enabled = preferences.gamepad_enabled;
    let p = app.profile()?;
    app.edit_profile(&p.id, |p| {
        p.preferences = preferences;
        Ok(())
    })?;
    app.gamepad.set_enabled(&handle, gamepad_enabled);
    Ok(())
}

#[tauri::command]
pub async fn home(app: State<'_, App>) -> Result<Value> {
    let p = app.profile()?;
    let user = p.user_id.as_str();
    let main = [("UserId", user), ("Limit", "18"), ("Fields", FIELDS)];
    let resume_query = [
        ("UserId", user),
        ("Limit", "18"),
        ("Fields", FIELDS),
        ("MediaTypes", "Video"),
    ];
    let suggestions_query = [
        ("UserId", user),
        ("Limit", "8"),
        ("Fields", FIELDS),
        ("Type", "Movie,Series"),
        ("MediaType", "Video"),
    ];
    let views_query = [("UserId", user)];
    let (views, resume, next, latest, suggestions) = tokio::join!(
        app.get(&p, "UserViews", &views_query),
        app.get(&p, "UserItems/Resume", &resume_query),
        app.get(&p, "Shows/NextUp", &main),
        app.get(&p, "Items/Latest", &main),
        app.get(&p, "Items/Suggestions", &suggestions_query)
    );
    let later = p
        .later
        .iter()
        .cloned()
        .map(|i| app.decorate(&p, i))
        .collect::<Vec<_>>();
    Ok(json!({
        "libraries":app.list(&p, views?),
        "resume":app.list(&p, resume.unwrap_or(Value::Null)),
        "next":app.list(&p, next.unwrap_or(Value::Null)),
        "latest":app.list(&p, latest.unwrap_or(Value::Null)),
        "suggestions":app.list(&p, suggestions.unwrap_or(Value::Null)),
        "later":later
    }))
}

#[tauri::command]
pub async fn browse(
    app: State<'_, App>,
    parent: Option<String>,
    search: Option<String>,
    favorite: bool,
    start: u32,
    sort: Option<String>,
    order: Option<String>,
    unwatched: bool,
    collections_only: Option<bool>,
) -> Result<Value> {
    let p = app.profile()?;
    let start = start.to_string();
    let filters = match (favorite, unwatched) {
        (true, true) => "IsFavorite,IsUnplayed",
        (true, false) => "IsFavorite",
        (false, true) => "IsUnplayed",
        (false, false) => "",
    };
    let only_collections = collections_only.unwrap_or(false);
    let include_types = if only_collections {
        "BoxSet"
    } else if search.is_some() {
        "Movie,Series,BoxSet,Video"
    } else {
        "Movie,Series,Video"
    };
    let mut query = vec![
        ("UserId", p.user_id.as_str()),
        ("Fields", FIELDS),
        ("StartIndex", &start),
        ("Limit", "60"),
        ("Recursive", "true"),
        ("IncludeItemTypes", include_types),
        ("EnableTotalRecordCount", "true"),
        ("SortBy", sort.as_deref().unwrap_or("SortName")),
        ("SortOrder", order.as_deref().unwrap_or("Ascending")),
    ];
    if !only_collections {
        if let Some(parent) = &parent {
            validate_id(parent)?;
            query.push(("ParentId", parent));
        }
    }
    if let Some(search) = &search {
        query.push(("SearchTerm", search));
        query.retain(|(key, _)| *key != "SortBy");
    }
    if !filters.is_empty() {
        query.push(("Filters", filters));
    }
    let data = app.get(&p, "Items", &query).await?;
    let total = data["TotalRecordCount"].clone();
    let mut items = app.list(&p, data);
    if only_collections {
        attach_collection_posters(app.inner(), &p, &mut items).await;
    }
    Ok(json!({"total":total,"items":items}))
}

async fn attach_collection_posters(
    app: &App,
    p: &Profile,
    collections: &mut [Value],
) -> std::collections::HashMap<String, String> {
    let mut item_to_collection = std::collections::HashMap::new();
    let mut tasks = tokio::task::JoinSet::new();
    for (idx, col) in collections.iter().enumerate() {
        if let Some(cid) = col["Id"].as_str().map(str::to_owned) {
            let app_clone = app.clone();
            let profile_clone = p.clone();
            tasks.spawn(async move {
                let children = app_clone
                    .get(
                        &profile_clone,
                        "Items",
                        &[
                            ("ParentId", cid.as_str()),
                            ("UserId", profile_clone.user_id.as_str()),
                            ("Fields", "ParentBackdropItemId,ParentBackdropImageTags"),
                        ],
                    )
                    .await
                    .ok()
                    .map(|v| app_clone.list(&profile_clone, v))
                    .unwrap_or_default();
                let mut posters: Vec<String> = Vec::new();
                let mut member_ids: Vec<String> = Vec::new();
                for child in children {
                    if let Some(child_id) = child["Id"].as_str() {
                        member_ids.push(child_id.to_owned());
                    }
                    if posters.len() < 8 {
                        if let Some(url) = child["Poster"]
                            .as_str()
                            .or_else(|| child["Frame"].as_str())
                            .map(str::to_owned)
                        {
                            if !posters.contains(&url) {
                                posters.push(url);
                            }
                        }
                    }
                }
                (idx, cid, posters, member_ids)
            });
        }
    }
    while let Some(res) = tasks.join_next().await {
        if let Ok((idx, cid, posters, member_ids)) = res {
            for mid in member_ids {
                item_to_collection.entry(mid).or_insert_with(|| cid.clone());
            }
            if let Some(col) = collections.get_mut(idx) {
                if !posters.is_empty() {
                    if col["Poster"].is_null() {
                        col["Poster"] = json!(posters[0]);
                    }
                    col["CarouselPosters"] = json!(posters);
                }
            }
        }
    }
    item_to_collection
}

fn is_anime_item(item: &Value) -> bool {
    let has_anime_tag = item["Tags"].as_array().is_some_and(|tags| {
        tags.iter()
            .any(|t| t.as_str().is_some_and(|s| s.eq_ignore_ascii_case("anime")))
    });
    if has_anime_tag {
        return true;
    }
    let is_anim = item["Genres"]
        .as_array()
        .is_some_and(|g| g.iter().any(|x| x.as_str() == Some("Animation")));
    let is_jp = item["OriginalLanguage"].as_str() == Some("ja")
        || item["ProductionLocations"]
            .as_array()
            .is_some_and(|locs| locs.iter().any(|l| l.as_str() == Some("Japan")));
    is_anim && is_jp
}

fn has_genre(item: &Value, names: &[&str]) -> bool {
    item["Genres"].as_array().is_some_and(|g| {
        g.iter()
            .filter_map(Value::as_str)
            .any(|x| names.iter().any(|n| x.eq_ignore_ascii_case(n)))
    })
}

fn has_tag(item: &Value, names: &[&str]) -> bool {
    item["Tags"].as_array().is_some_and(|t| {
        t.iter()
            .filter_map(Value::as_str)
            .any(|x| names.iter().any(|n| x.eq_ignore_ascii_case(n)))
    })
}

fn rating_of(item: &Value) -> f64 {
    item["CommunityRating"].as_f64().unwrap_or(0.0)
}

fn balance_shelf(
    mut pool: Vec<Value>,
    membership: &std::collections::HashMap<String, String>,
    max_per_collection: usize,
    preview_limit: usize,
    sort_by_rating: bool,
) -> (Vec<Value>, Vec<Value>) {
    if sort_by_rating {
        pool.sort_by(|a, b| {
            rating_of(b)
                .partial_cmp(&rating_of(a))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
    }
    let mut counts: std::collections::HashMap<&str, usize> = std::collections::HashMap::new();
    let mut preview = Vec::new();
    for item in &pool {
        if preview.len() >= preview_limit {
            break;
        }
        if let Some(id) = item["Id"].as_str() {
            if let Some(cid) = membership.get(id) {
                let c = counts.entry(cid.as_str()).or_insert(0);
                if *c >= max_per_collection {
                    continue;
                }
                *c += 1;
            }
        }
        preview.push(item.clone());
    }
    (preview, pool)
}

#[tauri::command]
pub async fn library_shelves(app: State<'_, App>) -> Result<Value> {
    let p = app.profile()?;
    let user = p.user_id.as_str();
    let media = async {
        let mut media = Vec::new();
        let mut seen = std::collections::HashSet::new();
        let mut start = 0;
        loop {
            let offset = start.to_string();
            let page = app
                .get(
                    &p,
                    "Items",
                    &[
                        ("UserId", user),
                        ("Recursive", "true"),
                        ("IncludeItemTypes", "Movie,Series"),
                        ("StartIndex", &offset),
                        ("Limit", "250"),
                        ("SortBy", "DateCreated,SortName"),
                        ("SortOrder", "Descending"),
                        ("Fields", SHELF_FIELDS),
                    ],
                )
                .await?;
            let total = page["TotalRecordCount"].as_u64();
            let items = app.list(&p, page);
            start += items.len();
            let previous = media.len();
            media.extend(items.into_iter().filter(|item| {
                item["Id"]
                    .as_str()
                    .is_some_and(|id| seen.insert(id.to_owned()))
            }));
            if media.len() == previous || total.is_none_or(|count| start as u64 >= count) {
                return Ok::<_, String>(media);
            }
        }
    };
    let col_query = [
        ("UserId", user),
        ("Recursive", "true"),
        ("IncludeItemTypes", "BoxSet"),
        ("SortBy", "SortName"),
        ("SortOrder", "Ascending"),
        ("Fields", FIELDS),
    ];
    let (media_res, col_res) = tokio::join!(media, app.get(&p, "Items", &col_query),);
    let all_media = media_res?;
    let mut collections = app.list(&p, col_res.unwrap_or(Value::Null));
    let membership = attach_collection_posters(app.inner(), &p, &mut collections).await;

    let mut shelves: Vec<Value> = Vec::new();
    let mut push_shelf =
        |id: &str, title: &str, subtitle: &str, preview: Vec<Value>, all: Vec<Value>| {
            if all.is_empty() {
                return;
            }
            shelves.push(json!({
                "id": id,
                "title": title,
                "subtitle": subtitle,
                "total": all.len(),
                "items": preview,
                "all": all,
            }));
        };

    // 1. Collections
    if !collections.is_empty() {
        let preview = collections.iter().take(18).cloned().collect();
        push_shelf(
            "collections",
            "Collections",
            "Your curated franchise hubs",
            preview,
            collections,
        );
    }

    // 2. Recently Added (franchise-balanced preview)
    if !all_media.is_empty() {
        let (preview, all) = balance_shelf(all_media.clone(), &membership, 3, 18, false);
        push_shelf(
            "recent",
            "Recently Added",
            "Latest arrivals in your library",
            preview,
            all,
        );
    }

    // 3. English Movies (non-anime)
    let english_movies: Vec<Value> = all_media
        .iter()
        .filter(|i| {
            i["Type"].as_str() == Some("Movie")
                && i["OriginalLanguage"].as_str() == Some("en")
                && !is_anime_item(i)
        })
        .cloned()
        .collect();
    if english_movies.len() >= 3 {
        let (preview, all) = balance_shelf(english_movies, &membership, 3, 18, true);
        push_shelf(
            "english-movies",
            "English Movies",
            "Live-action & Western cinema",
            preview,
            all,
        );
    }

    // 4. Regional & Indian Cinema
    let regional_langs = [
        ("ml", "Malayalam Movies"),
        ("ta", "Tamil Movies"),
        ("hi", "Hindi Movies"),
        ("te", "Telugu Movies"),
        ("kn", "Kannada Movies"),
    ];
    let mut dedicated_languages = std::collections::HashSet::new();
    for (code, label) in regional_langs {
        let lang_items: Vec<Value> = all_media
            .iter()
            .filter(|i| {
                i["Type"].as_str() == Some("Movie") && i["OriginalLanguage"].as_str() == Some(code)
            })
            .cloned()
            .collect();
        if lang_items.len() >= 3 {
            dedicated_languages.insert(code);
            let (preview, all) = balance_shelf(lang_items, &membership, 3, 18, true);
            push_shelf(
                &format!("lang-{code}"),
                label,
                "Regional cinema",
                preview,
                all,
            );
        }
    }
    {
        let indian: Vec<Value> = all_media
            .iter()
            .filter(|i| {
                let language = i["OriginalLanguage"].as_str().unwrap_or_default();
                i["Type"].as_str() == Some("Movie")
                    && !dedicated_languages.contains(language)
                    && (matches!(language, "ml" | "ta" | "hi" | "te" | "kn")
                        || i["ProductionLocations"].as_array().is_some_and(|l| {
                            l.iter().any(|x| {
                                x.as_str().is_some_and(|s| s.eq_ignore_ascii_case("India"))
                            })
                        }))
            })
            .cloned()
            .collect();
        if indian.len() >= 2 {
            let (preview, all) = balance_shelf(indian, &membership, 3, 18, true);
            push_shelf(
                "indian-cinema",
                "Indian & Regional Cinema",
                "Malayalam, Tamil & more",
                preview,
                all,
            );
        }
    }

    // 5. Anime Series
    let anime_series: Vec<Value> = all_media
        .iter()
        .filter(|i| i["Type"].as_str() == Some("Series") && is_anime_item(i))
        .cloned()
        .collect();
    if anime_series.len() >= 2 {
        let (preview, all) = balance_shelf(anime_series, &membership, 3, 18, true);
        push_shelf(
            "anime-series",
            "Anime Series",
            "Episodic anime in your library",
            preview,
            all,
        );
    }

    // 6. Anime Movies
    let anime_movies: Vec<Value> = all_media
        .iter()
        .filter(|i| i["Type"].as_str() == Some("Movie") && is_anime_item(i))
        .cloned()
        .collect();
    if anime_movies.len() >= 3 {
        let (preview, all) = balance_shelf(anime_movies, &membership, 3, 18, true);
        push_shelf(
            "anime-movies",
            "Anime Movies",
            "Feature-length Japanese animation",
            preview,
            all,
        );
    }

    // 7. TV Shows (non-anime)
    let tv_shows: Vec<Value> = all_media
        .iter()
        .filter(|i| i["Type"].as_str() == Some("Series") && !is_anime_item(i))
        .cloned()
        .collect();
    if tv_shows.len() >= 2 {
        let (preview, all) = balance_shelf(tv_shows, &membership, 3, 18, true);
        push_shelf(
            "tv-shows",
            "TV Shows",
            "Series in your library",
            preview,
            all,
        );
    }

    // 8. Dynamic Mood / Genre Shelves (capped at 4 strongest, franchise-balanced max 2 per collection)
    let mood_candidates: Vec<(&str, &str, &str, Vec<Value>)> = vec![
        (
            "superhero",
            "Superhero & Comic Book",
            "Caped crusaders & graphic novel adaptations",
            all_media
                .iter()
                .filter(|i| {
                    has_tag(
                        i,
                        &[
                            "superhero",
                            "based on comic",
                            "marvel cinematic universe",
                            "dc extended universe",
                        ],
                    )
                })
                .cloned()
                .collect(),
        ),
        (
            "action-thriller",
            "Action & Thriller",
            "High-octane fights, heists & suspense",
            all_media
                .iter()
                .filter(|i| {
                    has_genre(i, &["Action", "Action & Adventure", "Thriller"])
                        || has_tag(i, &["martial arts"])
                })
                .cloned()
                .collect(),
        ),
        (
            "scifi-dystopia",
            "Sci-Fi & Dystopia",
            "Future worlds, tech & time travel",
            all_media
                .iter()
                .filter(|i| {
                    has_genre(i, &["Science Fiction", "Sci-Fi & Fantasy"])
                        || has_tag(i, &["dystopia", "cyberpunk"])
                })
                .cloned()
                .collect(),
        ),
        (
            "crime-drama",
            "Crime & Drama",
            "Gritty stories & character studies",
            all_media
                .iter()
                .filter(|i| has_genre(i, &["Crime", "Drama"]))
                .cloned()
                .collect(),
        ),
        (
            "fantasy-adventure",
            "Fantasy & Adventure",
            "Epic quests & mythic worlds",
            all_media
                .iter()
                .filter(|i| has_genre(i, &["Fantasy", "Adventure"]))
                .cloned()
                .collect(),
        ),
    ];

    let mut added_moods = 0;
    for (id, title, subtitle, pool) in mood_candidates {
        if added_moods >= 4 {
            break;
        }
        if pool.len() >= 3 {
            let (preview, all) = balance_shelf(pool, &membership, 2, 18, true);
            if preview.len() >= 3 {
                push_shelf(id, title, subtitle, preview, all);
                added_moods += 1;
            }
        }
    }

    // 9. Top Rated
    let top_rated: Vec<Value> = all_media
        .iter()
        .filter(|i| rating_of(i) >= 7.4)
        .cloned()
        .collect();
    if top_rated.len() >= 3 {
        let (preview, all) = balance_shelf(top_rated, &membership, 2, 18, true);
        push_shelf(
            "top-rated",
            "Top Rated",
            "Highest-scoring titles in your library",
            preview,
            all,
        );
    }

    shelves.truncate(10);
    Ok(json!({ "shelves": shelves, "totalTitles": all_media.len() }))
}

#[tauri::command]
pub async fn details(app: State<'_, App>, id: String) -> Result<Value> {
    validate_id(&id)?;
    let p = app.profile()?;
    let query = [("UserId", p.user_id.as_str()), ("Fields", FIELDS)];
    let item = app.get(&p, &format!("Items/{id}"), &query).await?;
    let children = match item["Type"].as_str() {
        Some("Series") => app.get(&p, &format!("Shows/{id}/Seasons"), &query).await?,
        Some("Season") => {
            let series = item["SeriesId"]
                .as_str()
                .ok_or("Missing series information.")?;
            validate_id(series)?;
            app.get(
                &p,
                &format!("Shows/{series}/Episodes"),
                &[
                    ("SeasonId", &id),
                    ("UserId", &p.user_id),
                    ("Fields", FIELDS),
                ],
            )
            .await?
        }
        Some("BoxSet") => {
            app.get(
                &p,
                "Items",
                &[
                    ("ParentId", &id),
                    ("UserId", &p.user_id),
                    ("Fields", FIELDS),
                ],
            )
            .await?
        }
        Some("Person") => {
            app.get(
                &p,
                "Items",
                &[
                    ("PersonIds", &id),
                    ("UserId", &p.user_id),
                    ("Recursive", "true"),
                    ("Fields", FIELDS),
                    ("IncludeItemTypes", "Movie,Series"),
                ],
            )
            .await?
        }
        _ => Value::Null,
    };
    Ok(json!({"item":app.decorate(&p,item),"children":app.list(&p,children)}))
}

#[tauri::command]
pub async fn next_episode(
    app: State<'_, App>,
    id: String,
    series: String,
) -> Result<Option<Value>> {
    validate_id(&id)?;
    validate_id(&series)?;
    let p = app.profile()?;
    let all = app
        .get(
            &p,
            &format!("Shows/{series}/Episodes"),
            &[
                ("UserId", &p.user_id),
                ("StartItemId", &id),
                ("Limit", "2"),
                ("Fields", FIELDS),
            ],
        )
        .await?;
    let items = app.list(&p, all);
    Ok(items
        .iter()
        .position(|item| item["Id"] == id)
        .and_then(|index| items.get(index + 1))
        .cloned())
}

#[tauri::command]
pub async fn item_action(
    app: State<'_, App>,
    item: Value,
    action: String,
    enabled: bool,
) -> Result<()> {
    let id = item_id(&item)?;
    let p = app.profile()?;
    match action.as_str() {
        "later" => app.edit_profile(&p.id, |p| {
            p.later.retain(|i| i["Id"] != id);
            if enabled {
                p.later.insert(0, item.clone());
            }
            Ok(())
        }),
        "favorite" | "played" => {
            let section = if action == "favorite" {
                "UserFavoriteItems"
            } else {
                "UserPlayedItems"
            };
            let path = format!("{section}/{id}");
            let request = app.request(
                &p,
                if enabled {
                    Method::POST
                } else {
                    Method::DELETE
                },
                &path,
            )?;
            checked(request.query(&[("UserId", &p.user_id)])).await?;
            Ok(())
        }
        _ => Err("Unknown title action.".into()),
    }
}

#[tauri::command]
pub async fn scan_library(app: State<'_, App>) -> Result<()> {
    let p = app.profile()?;
    checked(app.request(&p, Method::POST, "Library/Refresh")?).await?;
    Ok(())
}

#[tauri::command]
pub async fn list_collections(app: State<'_, App>, item_id: Option<String>) -> Result<Vec<Value>> {
    if let Some(id) = &item_id {
        validate_id(id)?;
    }
    let p = app.profile()?;
    let data = app
        .get(
            &p,
            "Items",
            &[
                ("UserId", p.user_id.as_str()),
                ("IncludeItemTypes", "BoxSet"),
                ("Recursive", "true"),
                ("SortBy", "SortName"),
                ("SortOrder", "Ascending"),
                ("Fields", FIELDS),
            ],
        )
        .await?;
    let mut collections = app.list(&p, data);
    attach_collection_posters(app.inner(), &p, &mut collections).await;
    if let Some(target_id) = item_id {
        let mut checks = tokio::task::JoinSet::new();
        for (idx, col) in collections.iter().enumerate() {
            if let Some(cid) = col["Id"].as_str().map(str::to_owned) {
                let app_clone = app.inner().clone();
                let profile_clone = p.clone();
                let tid = target_id.clone();
                checks.spawn(async move {
                    let found = app_clone
                        .get(
                            &profile_clone,
                            "Items",
                            &[
                                ("ParentId", cid.as_str()),
                                ("UserId", profile_clone.user_id.as_str()),
                                ("EnableImages", "false"),
                                ("EnableUserData", "false"),
                            ],
                        )
                        .await
                        .ok()
                        .and_then(|v| {
                            v["Items"].as_array().map(|items| {
                                items.iter().any(|child| {
                                    child["Id"]
                                        .as_str()
                                        .is_some_and(|id| id.eq_ignore_ascii_case(&tid))
                                })
                            })
                        })
                        .unwrap_or(false);
                    (idx, found)
                });
            }
        }
        while let Some(res) = checks.join_next().await {
            if let Ok((idx, found)) = res {
                if let Some(col) = collections.get_mut(idx) {
                    col["InCollection"] = json!(found);
                }
            }
        }
    }
    Ok(collections)
}

#[tauri::command]
pub async fn create_collection(
    app: State<'_, App>,
    name: String,
    ids: Vec<String>,
) -> Result<Value> {
    let trimmed = name.trim();
    if trimmed.is_empty() {
        return Err("Enter a collection name.".into());
    }
    for id in &ids {
        validate_id(id)?;
    }
    let p = app.profile()?;
    let joined = ids.join(",");
    let mut query = vec![("Name", trimmed), ("IsLocked", "false")];
    if !joined.is_empty() {
        query.push(("Ids", joined.as_str()));
    }
    let created: Value = checked(app.request(&p, Method::POST, "Collections")?.query(&query))
        .await?
        .json()
        .await
        .map_err(|_| "Jellyfin returned an unreadable collection response.")?;
    Ok(created)
}

#[tauri::command]
pub async fn add_to_collection(
    app: State<'_, App>,
    collection_id: String,
    item_ids: Vec<String>,
) -> Result<()> {
    validate_id(&collection_id)?;
    if item_ids.is_empty() {
        return Err("Choose at least one title to add.".into());
    }
    for id in &item_ids {
        validate_id(id)?;
    }
    let p = app.profile()?;
    let joined = item_ids.join(",");
    checked(
        app.request(&p, Method::POST, &format!("Collections/{collection_id}/Items"))?
            .query(&[("ids", joined.as_str())]),
    )
    .await?;
    Ok(())
}

#[tauri::command]
pub async fn remove_from_collection(
    app: State<'_, App>,
    collection_id: String,
    item_ids: Vec<String>,
) -> Result<()> {
    validate_id(&collection_id)?;
    if item_ids.is_empty() {
        return Err("Choose at least one title to remove.".into());
    }
    for id in &item_ids {
        validate_id(id)?;
    }
    let p = app.profile()?;
    let joined = item_ids.join(",");
    checked(
        app.request(
            &p,
            Method::DELETE,
            &format!("Collections/{collection_id}/Items"),
        )?
        .query(&[("ids", joined.as_str())]),
    )
    .await?;
    Ok(())
}

#[tauri::command]
pub async fn delete_collection(app: State<'_, App>, collection_id: String) -> Result<()> {
    validate_id(&collection_id)?;
    let p = app.profile()?;
    checked(app.request(&p, Method::DELETE, &format!("Items/{collection_id}"))?).await?;
    Ok(())
}

#[tauri::command]
pub async fn playback(
    app: State<'_, App>,
    id: String,
    quality: u32,
    fallback: bool,
    compatibility: bool,
    audio: Option<i32>,
    subtitle: Option<i32>,
    source_id: Option<String>,
) -> Result<Value> {
    validate_id(&id)?;
    if let Some(sid) = &source_id {
        validate_id(sid)?;
    }
    let p = app.profile()?;
    let cap = if quality == 0 {
        120_000_000
    } else {
        quality.saturating_mul(1_000_000)
    };
    let direct =
        quality == 0 && !fallback && !compatibility && audio.is_none() && subtitle.is_none();
    let segment_container = if compatibility { "mp4" } else { "ts" };
    let build_body = |ms_id: Option<&str>| {
        let mut obj = json!({
            "UserId":p.user_id,"MaxStreamingBitrate":cap,
            "EnableDirectPlay":direct,"EnableDirectStream":direct,"EnableTranscoding":true,
            "AllowVideoStreamCopy":!compatibility,"AllowAudioStreamCopy":!compatibility,
            "AudioStreamIndex":audio,"SubtitleStreamIndex":subtitle.unwrap_or(-1),
            "DeviceProfile":{
                "Name":"Findroid Desktop","MaxStreamingBitrate":cap,
                "DirectPlayProfiles":[
                    {"Container":"mp4,m4v","Type":"Video","VideoCodec":"h264,av1","AudioCodec":"aac,mp3,ac3,eac3"},
                    {"Container":"webm","Type":"Video","VideoCodec":"vp8,vp9,av1","AudioCodec":"opus,vorbis"}],
                "TranscodingProfiles":[{"Container":segment_container,"Type":"Video","Protocol":"hls","Context":"Streaming",
                    "VideoCodec":"h264","AudioCodec":"aac","MinSegments":1,"BreakOnNonKeyFrames":true,"MaxAudioChannels":"2"}],
                "SubtitleProfiles":[{"Format":"vtt","Method":"External"},{"Format":"srt","Method":"External"},
                    {"Format":"pgs","Method":"Encode"},{"Format":"dvdsub","Method":"Encode"},{"Format":"dvbsub","Method":"Encode"}]
            }
        });
        if let Some(sid) = ms_id {
            obj["MediaSourceId"] = json!(sid);
        }
        obj
    };
    // Jellyfin only honors AudioStreamIndex / SubtitleStreamIndex in PlaybackInfo when MediaSourceId is set.
    let initial_ms_id = source_id
        .as_deref()
        .or_else(|| (audio.is_some() || subtitle.is_some()).then_some(id.as_str()));
    let mut response: Value = checked(
        app.request(&p, Method::POST, &format!("Items/{id}/PlaybackInfo"))?
            .query(&[("UserId", &p.user_id)])
            .json(&build_body(initial_ms_id)),
    )
    .await?
    .json()
    .await
    .map_err(|_| "Jellyfin returned invalid playback information.")?;
    let mut source = response["MediaSources"]
        .as_array()
        .into_iter()
        .flatten()
        .find(|s| {
            (direct && s["SupportsDirectPlay"].as_bool().unwrap_or(false))
                || s["TranscodingUrl"].is_string()
        })
        .cloned()
        .ok_or("Jellyfin could not provide a playable stream for this title.")?;
    let resolved_source_id = item_id(&source)?.to_string();
    // If multi-version item had a different MediaSourceId than the item ID, re-request once with the real MediaSourceId.
    if (audio.is_some() || subtitle.is_some())
        && initial_ms_id != Some(resolved_source_id.as_str())
    {
        if let Ok(resp) = checked(
            app.request(&p, Method::POST, &format!("Items/{id}/PlaybackInfo"))?
                .query(&[("UserId", &p.user_id)])
                .json(&build_body(Some(&resolved_source_id))),
        )
        .await
        {
            if let Ok(retry_json) = resp.json::<Value>().await {
                if let Some(retry_source) = retry_json["MediaSources"]
                    .as_array()
                    .into_iter()
                    .flatten()
                    .find(|s| s["TranscodingUrl"].is_string())
                    .cloned()
                {
                    response = retry_json;
                    source = retry_source;
                }
            }
        }
    }
    let source = &source;
    let source_id = item_id(source)?;
    let direct = direct && source["SupportsDirectPlay"].as_bool().unwrap_or(false);
    let path = if direct {
        let extension = if source["Container"] == "webm" {
            "webm"
        } else {
            "mp4"
        };
        format!("Videos/{id}/stream.{extension}?static=true&mediaSourceId={source_id}")
    } else {
        source["TranscodingUrl"]
            .as_str()
            .and_then(|u| media_path(&p.server, u))
            .ok_or("Jellyfin returned an invalid transcode URL.")?
    };
    let mut tracks = Vec::new();
    for track in source["MediaStreams"].as_array().into_iter().flatten() {
        let Some(index) = track["Index"].as_i64() else {
            continue;
        };
        let label = track["DisplayTitle"]
            .as_str()
            .or(track["Language"].as_str())
            .unwrap_or("Track");
        match track["Type"].as_str() {
            Some("Audio") => tracks.push(json!({"index":index,"label":label,"kind":"audio"})),
            Some("Subtitle") => {
                let codec = track["Codec"].as_str().unwrap_or("");
                let text = track["IsTextSubtitleStream"].as_bool().unwrap_or(matches!(
                    codec,
                    "subrip" | "srt" | "webvtt" | "vtt" | "ass" | "ssa" | "mov_text"
                ));
                let url = text.then(|| {
                    app.media_url(
                        &p,
                        &format!("Videos/{id}/{source_id}/Subtitles/{index}/Stream.vtt"),
                    )
                });
                tracks.push(json!({"index":index,"label":label,"kind":"subtitle","url":url}));
            }
            _ => {}
        }
    }
    let segments_path = format!("MediaSegments/{id}");
    let item_path = format!("Items/{id}");
    let meta_query = [("UserId", p.user_id.as_str()), ("Fields", "Chapters,Trickplay")];
    let (segments_res, meta_res) = tokio::join!(
        app.get(&p, &segments_path, &[]),
        app.get(&p, &item_path, &meta_query),
    );
    let segments = segments_res
        .ok()
        .and_then(|v| v["Items"].as_array().cloned())
        .unwrap_or_default();
    let meta = meta_res.ok().unwrap_or(Value::Null);
    let chapters: Vec<Value> = meta["Chapters"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|chapter| {
            let start = chapter["StartPositionTicks"].as_i64()? as f64 / 10_000_000.0;
            let name = chapter["Name"].as_str().unwrap_or_default().trim();
            Some(json!({
                "name": name,
                "start": start,
            }))
        })
        .collect();
    let trickplay = meta["Trickplay"]
        .as_object()
        .and_then(|by_source| {
            by_source
                .get(source_id)
                .or_else(|| by_source.values().next())
                .and_then(Value::as_object)
        })
        .and_then(|by_width| {
            by_width
                .values()
                .filter_map(|info| {
                    let width = info["Width"].as_u64()?;
                    let height = info["Height"].as_u64()?;
                    let tile_width = info["TileWidth"].as_u64()?;
                    let tile_height = info["TileHeight"].as_u64()?;
                    let thumbnail_count = info["ThumbnailCount"].as_u64()?;
                    let interval = info["Interval"].as_u64()?;
                    if width == 0 || height == 0 || tile_width == 0 || tile_height == 0 || interval == 0 {
                        return None;
                    }
                    Some((width, height, tile_width, tile_height, thumbnail_count, interval))
                })
                .min_by_key(|(w, ..)| w.abs_diff(320))
        })
        .map(|(width, height, tile_width, tile_height, thumbnail_count, interval)| {
            let url_template = app.media_url(
                &p,
                &format!("Videos/{id}/Trickplay/{width}/{{index}}.jpg?mediaSourceId={source_id}"),
            );
            json!({
                "width": width,
                "height": height,
                "tileWidth": tile_width,
                "tileHeight": tile_height,
                "thumbnailCount": thumbnail_count,
                "interval": interval,
                "urlTemplate": url_template,
            })
        });
    Ok(json!({
        "url": app.media_url(&p, &path),
        "source": source_id,
        "session": response["PlaySessionId"],
        "method": if direct { "DirectPlay" } else { "Transcode" },
        "tracks": tracks,
        "segments": segments,
        "chapters": chapters,
        "trickplay": trickplay,
    }))
}

#[tauri::command]
pub async fn report(
    app: State<'_, App>,
    id: String,
    phase: String,
    position: f64,
    paused: bool,
    source: Option<String>,
    play_session: Option<String>,
    method: String,
    offline: bool,
) -> Result<()> {
    validate_id(&id)?;
    let p = app.profile()?;
    if offline {
        return app.edit_profile(&p.id, |p| {
            if let Some(entry) = p.downloads.iter_mut().find(|entry| entry.item["Id"] == id) {
                entry.position = position.max(0.0);
            }
            Ok(())
        });
    }
    let path = match phase.as_str() {
        "start" => "Sessions/Playing",
        "progress" => "Sessions/Playing/Progress",
        "stop" => "Sessions/Playing/Stopped",
        _ => return Err("Unknown playback report.".into()),
    };
    let req = app.request(&p, Method::POST, path)?.json(&json!({
        "ItemId":id,"PositionTicks":(position.max(0.0)*10_000_000.0) as u64,"IsPaused":paused,
        "CanSeek":true,"MediaSourceId":source,"PlaySessionId":play_session,"PlayMethod":method
    }));
    let result = checked(req).await.map(|_| ());
    if phase == "stop" && method == "Transcode" {
        if let Some(session) = play_session {
            if let Ok(stop) = app.request(&p, Method::DELETE, "Videos/ActiveEncodings") {
                let _ = stop
                    .query(&[("DeviceId", &app.device), ("PlaySessionId", &session)])
                    .send()
                    .await;
            }
        }
    }
    result
}
