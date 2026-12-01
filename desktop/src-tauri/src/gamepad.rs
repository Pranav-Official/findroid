use gilrs::{Axis, Button, Event, EventType, GamepadId, Gilrs};
use serde::{Deserialize, Serialize};
use std::{
    collections::HashMap,
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc, Mutex,
    },
    time::{Duration, Instant},
};
use tauri::{AppHandle, Emitter, Manager};

const POLL_INTERVAL: Duration = Duration::from_millis(12);
const REPEAT_DELAY: Duration = Duration::from_millis(360);
const REPEAT_RATE: Duration = Duration::from_millis(115);
const STICK_ENGAGE: f32 = 0.58;
const STICK_RELEASE: f32 = 0.34;
const TRIGGER_ENGAGE: f32 = 0.60;
const TRIGGER_RELEASE: f32 = 0.25;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ControllerStyle {
    Xbox,
    Playstation,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ControllerPromptPreference {
    Auto,
    Xbox,
    Playstation,
}

impl Default for ControllerPromptPreference {
    fn default() -> Self {
        Self::Auto
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct ConnectedGamepad {
    pub id: usize,
    pub name: String,
    pub style: ControllerStyle,
    pub vendor_id: Option<u16>,
    pub product_id: Option<u16>,
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize)]
pub struct GamepadStatus {
    pub available: bool,
    pub enabled: bool,
    pub active_id: Option<usize>,
    pub active_style: Option<ControllerStyle>,
    pub controllers: Vec<ConnectedGamepad>,
    pub error: Option<String>,
}

#[derive(Clone, Debug, Serialize)]
pub struct GamepadActionEvent {
    pub action: &'static str,
    pub style: ControllerStyle,
    pub repeat: bool,
    pub controller: String,
}

#[derive(Clone)]
pub struct GamepadRuntime {
    pub enabled: Arc<AtomicBool>,
    pub status: Arc<Mutex<GamepadStatus>>,
}

impl GamepadRuntime {
    pub fn new(enabled: bool) -> Self {
        Self {
            enabled: Arc::new(AtomicBool::new(enabled)),
            status: Arc::new(Mutex::new(GamepadStatus {
                available: true,
                enabled,
                ..GamepadStatus::default()
            })),
        }
    }

    pub fn set_enabled(&self, handle: &AppHandle, enabled: bool) {
        self.enabled.store(enabled, Ordering::Relaxed);
        let snapshot = {
            let mut status = self.status.lock().unwrap();
            status.enabled = enabled;
            status.clone()
        };
        let _ = handle.emit("gamepad:status", snapshot);
    }

    pub fn snapshot(&self) -> GamepadStatus {
        self.status.lock().unwrap().clone()
    }
}

pub fn detect_style(vendor_id: Option<u16>, name: &str) -> ControllerStyle {
    // Sony Interactive Entertainment (DualShock 3/4, DualSense, DualSense Edge)
    if vendor_id == Some(0x054c) {
        return ControllerStyle::Playstation;
    }
    // Microsoft Xbox controllers
    if vendor_id == Some(0x045e) {
        return ControllerStyle::Xbox;
    }
    let lower = name.trim().to_ascii_lowercase();
    if lower.contains("xbox") || lower.contains("x-box") || lower.contains("xinput") {
        return ControllerStyle::Xbox;
    }
    let is_playstation = lower == "wireless controller"
        || [
            "playstation",
            "dualshock",
            "dualsense",
            "ps5",
            "ps4",
            "ps3",
            "sony",
        ]
        .iter()
        .any(|needle| lower.contains(needle));
    if is_playstation {
        ControllerStyle::Playstation
    } else {
        ControllerStyle::Xbox
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Direction {
    Up,
    Down,
    Left,
    Right,
}

impl Direction {
    fn as_action(self) -> &'static str {
        match self {
            Self::Up => "up",
            Self::Down => "down",
            Self::Left => "left",
            Self::Right => "right",
        }
    }
}

#[derive(Default)]
struct RepeatState {
    direction: Option<Direction>,
    next_fire: Option<Instant>,
}

impl RepeatState {
    fn set(&mut self, dir: Option<Direction>, now: Instant) -> Option<Direction> {
        if dir == self.direction {
            return None;
        }
        self.direction = dir;
        self.next_fire = dir.map(|_| now + REPEAT_DELAY);
        dir
    }

    fn poll(&mut self, now: Instant) -> Option<Direction> {
        let dir = self.direction?;
        let due = self.next_fire?;
        if now >= due {
            self.next_fire = Some(now + REPEAT_RATE);
            Some(dir)
        } else {
            None
        }
    }

    fn clear(&mut self) {
        self.direction = None;
        self.next_fire = None;
    }
}

#[derive(Default)]
struct DeviceInputState {
    dpad_up: bool,
    dpad_down: bool,
    dpad_left: bool,
    dpad_right: bool,
    dpad_axis_x: Option<Direction>,
    dpad_axis_y: Option<Direction>,
    stick_x: Option<Direction>,
    stick_y: Option<Direction>,
    lt_down: bool,
    rt_down: bool,
}

impl DeviceInputState {
    fn update_axis(current: &mut Option<Direction>, value: f32, pos: Direction, neg: Direction) {
        *current = match *current {
            Some(dir) if dir == pos => (value > STICK_RELEASE).then_some(pos),
            Some(dir) if dir == neg => (value < -STICK_RELEASE).then_some(neg),
            _ => {
                if value >= STICK_ENGAGE {
                    Some(pos)
                } else if value <= -STICK_ENGAGE {
                    Some(neg)
                } else {
                    None
                }
            }
        };
    }

    fn active_direction(&self) -> Option<Direction> {
        if self.dpad_up {
            Some(Direction::Up)
        } else if self.dpad_down {
            Some(Direction::Down)
        } else if self.dpad_left {
            Some(Direction::Left)
        } else if self.dpad_right {
            Some(Direction::Right)
        } else if let Some(dir) = self.dpad_axis_y {
            Some(dir)
        } else if let Some(dir) = self.dpad_axis_x {
            Some(dir)
        } else if let Some(dir) = self.stick_y {
            Some(dir)
        } else {
            self.stick_x
        }
    }
}

fn collect_controllers(gilrs: &Gilrs) -> Vec<ConnectedGamepad> {
    let mut list: Vec<_> = gilrs
        .gamepads()
        .filter(|(_, gp)| gp.is_connected())
        .map(|(id, gp)| {
            let name = gp.name().trim().to_string();
            let name = if name.is_empty() {
                "Controller".to_string()
            } else {
                name
            };
            let vendor_id = gp.vendor_id();
            let product_id = gp.product_id();
            ConnectedGamepad {
                id: usize::from(id),
                style: detect_style(vendor_id, &name),
                name,
                vendor_id,
                product_id,
            }
        })
        .collect();
    list.sort_by_key(|c| c.id);
    list
}

fn update_status(
    runtime: &GamepadRuntime,
    handle: &AppHandle,
    controllers: Vec<ConnectedGamepad>,
    preferred_active: Option<usize>,
) {
    let enabled = runtime.enabled.load(Ordering::Relaxed);
    let active = preferred_active
        .and_then(|id| controllers.iter().find(|c| c.id == id))
        .or_else(|| controllers.first());
    let next = GamepadStatus {
        available: true,
        enabled,
        active_id: active.map(|c| c.id),
        active_style: active.map(|c| c.style),
        controllers,
        error: None,
    };
    let changed = {
        let mut status = runtime.status.lock().unwrap();
        if *status != next {
            *status = next.clone();
            true
        } else {
            false
        }
    };
    if changed {
        let _ = handle.emit("gamepad:status", next);
    }
}

fn window_accepts_input(handle: &AppHandle) -> bool {
    handle
        .get_webview_window("main")
        .and_then(|window| window.is_focused().ok())
        .unwrap_or(true)
}

fn emit_action(
    handle: &AppHandle,
    action: &'static str,
    style: ControllerStyle,
    controller: &str,
    repeat: bool,
) {
    if !window_accepts_input(handle) {
        return;
    }
    let _ = handle.emit(
        "gamepad:action",
        GamepadActionEvent {
            action,
            style,
            repeat,
            controller: controller.to_string(),
        },
    );
}

pub fn spawn(handle: AppHandle, runtime: GamepadRuntime) {
    let _ = std::thread::Builder::new()
        .name("findroid-gamepad".into())
        .spawn(move || {
            let mut gilrs = match Gilrs::new() {
                Ok(gilrs) => gilrs,
                Err(err) => {
                    let mut status = runtime.status.lock().unwrap();
                    status.available = false;
                    status.error = Some(format!("Native controller backend unavailable: {err}"));
                    let snapshot = status.clone();
                    drop(status);
                    let _ = handle.emit("gamepad:status", snapshot);
                    return;
                }
            };

            let mut active_id: Option<usize> = None;
            let mut active_style = ControllerStyle::Xbox;
            let mut active_name = String::from("Controller");
            let mut devices: HashMap<GamepadId, DeviceInputState> = HashMap::new();
            let mut repeat = RepeatState::default();

            let initial = collect_controllers(&gilrs);
            if let Some(first) = initial.first() {
                active_id = Some(first.id);
                active_style = first.style;
                active_name = first.name.clone();
            }
            update_status(&runtime, &handle, initial, active_id);

            loop {
                let enabled = runtime.enabled.load(Ordering::Relaxed);
                let now = Instant::now();
                let mut status_dirty = false;

                while let Some(Event { id, event, .. }) = gilrs.next_event() {
                    let numeric_id = usize::from(id);
                    match event {
                        EventType::Connected => {
                            let gp = gilrs.gamepad(id);
                            let name = gp.name().trim();
                            let name = if name.is_empty() { "Controller" } else { name };
                            active_id = Some(numeric_id);
                            active_style = detect_style(gp.vendor_id(), name);
                            active_name = name.to_string();
                            devices.entry(id).or_default();
                            status_dirty = true;
                        }
                        EventType::Disconnected => {
                            devices.remove(&id);
                            if active_id == Some(numeric_id) {
                                active_id = None;
                                repeat.clear();
                            }
                            status_dirty = true;
                        }
                        _ => {
                            let gp = gilrs.gamepad(id);
                            let name = gp.name().trim();
                            let name = if name.is_empty() { "Controller" } else { name };
                            let style = detect_style(gp.vendor_id(), name);

                            if !enabled {
                                continue;
                            }

                            if active_id != Some(numeric_id) {
                                active_id = Some(numeric_id);
                                active_style = style;
                                active_name = name.to_string();
                                status_dirty = true;
                            }

                            let state = devices.entry(id).or_default();
                            match event {
                                EventType::ButtonPressed(button, _) => match button {
                                    Button::DPadUp => state.dpad_up = true,
                                    Button::DPadDown => state.dpad_down = true,
                                    Button::DPadLeft => state.dpad_left = true,
                                    Button::DPadRight => state.dpad_right = true,
                                    Button::South => {
                                        emit_action(&handle, "confirm", style, name, false);
                                    }
                                    Button::East => {
                                        emit_action(&handle, "back", style, name, false);
                                    }
                                    Button::West => {
                                        emit_action(&handle, "secondary", style, name, false);
                                    }
                                    Button::North => {
                                        emit_action(&handle, "tertiary", style, name, false);
                                    }
                                    Button::LeftTrigger => {
                                        emit_action(&handle, "prev_tab", style, name, false);
                                    }
                                    Button::RightTrigger => {
                                        emit_action(&handle, "next_tab", style, name, false);
                                    }
                                    Button::LeftTrigger2 => {
                                        if !state.lt_down {
                                            state.lt_down = true;
                                            emit_action(&handle, "page_up", style, name, false);
                                        }
                                    }
                                    Button::RightTrigger2 => {
                                        if !state.rt_down {
                                            state.rt_down = true;
                                            emit_action(&handle, "page_down", style, name, false);
                                        }
                                    }
                                    Button::Start => {
                                        emit_action(&handle, "menu", style, name, false);
                                    }
                                    Button::Select => {
                                        emit_action(&handle, "fullscreen", style, name, false);
                                    }
                                    _ => {}
                                },
                                EventType::ButtonReleased(button, _) => match button {
                                    Button::DPadUp => state.dpad_up = false,
                                    Button::DPadDown => state.dpad_down = false,
                                    Button::DPadLeft => state.dpad_left = false,
                                    Button::DPadRight => state.dpad_right = false,
                                    Button::LeftTrigger2 => state.lt_down = false,
                                    Button::RightTrigger2 => state.rt_down = false,
                                    _ => {}
                                },
                                EventType::ButtonChanged(button, value, _) => match button {
                                    Button::LeftTrigger2 => {
                                        if !state.lt_down && value >= TRIGGER_ENGAGE {
                                            state.lt_down = true;
                                            emit_action(&handle, "page_up", style, name, false);
                                        } else if state.lt_down && value <= TRIGGER_RELEASE {
                                            state.lt_down = false;
                                        }
                                    }
                                    Button::RightTrigger2 => {
                                        if !state.rt_down && value >= TRIGGER_ENGAGE {
                                            state.rt_down = true;
                                            emit_action(&handle, "page_down", style, name, false);
                                        } else if state.rt_down && value <= TRIGGER_RELEASE {
                                            state.rt_down = false;
                                        }
                                    }
                                    _ => {}
                                },
                                EventType::AxisChanged(axis, value, _) => match axis {
                                    Axis::LeftStickX => DeviceInputState::update_axis(
                                        &mut state.stick_x,
                                        value,
                                        Direction::Right,
                                        Direction::Left,
                                    ),
                                    Axis::LeftStickY => DeviceInputState::update_axis(
                                        &mut state.stick_y,
                                        value,
                                        Direction::Up,
                                        Direction::Down,
                                    ),
                                    Axis::DPadX => DeviceInputState::update_axis(
                                        &mut state.dpad_axis_x,
                                        value,
                                        Direction::Right,
                                        Direction::Left,
                                    ),
                                    Axis::DPadY => DeviceInputState::update_axis(
                                        &mut state.dpad_axis_y,
                                        value,
                                        Direction::Up,
                                        Direction::Down,
                                    ),
                                    _ => {}
                                },
                                _ => {}
                            }
                        }
                    }
                }

                if status_dirty {
                    let list = collect_controllers(&gilrs);
                    if active_id.is_none() {
                        if let Some(first) = list.first() {
                            active_id = Some(first.id);
                            active_style = first.style;
                            active_name = first.name.clone();
                        }
                    }
                    update_status(&runtime, &handle, list, active_id);
                }

                if enabled {
                    let current_dir = devices
                        .values()
                        .find_map(DeviceInputState::active_direction);
                    if let Some(dir) = repeat.set(current_dir, now) {
                        emit_action(&handle, dir.as_action(), active_style, &active_name, false);
                    } else if let Some(dir) = repeat.poll(now) {
                        emit_action(&handle, dir.as_action(), active_style, &active_name, true);
                    }
                } else {
                    repeat.clear();
                }

                std::thread::sleep(POLL_INTERVAL);
            }
        });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_playstation_and_xbox_controllers() {
        assert_eq!(
            detect_style(Some(0x054c), "Wireless Controller"),
            ControllerStyle::Playstation
        );
        assert_eq!(
            detect_style(None, "Sony DualSense Wireless Controller"),
            ControllerStyle::Playstation
        );
        assert_eq!(
            detect_style(None, "PS4 Controller"),
            ControllerStyle::Playstation
        );
        assert_eq!(
            detect_style(Some(0x045e), "Xbox Wireless Controller"),
            ControllerStyle::Xbox
        );
        assert_eq!(
            detect_style(Some(0x2dc8), "8BitDo Ultimate 2C Wireless"),
            ControllerStyle::Xbox
        );
    }

    #[test]
    fn stick_deadzone_hysteresis_and_repeat_behave_predictably() {
        let mut dev = DeviceInputState::default();
        DeviceInputState::update_axis(&mut dev.stick_y, 0.4, Direction::Up, Direction::Down);
        assert_eq!(dev.active_direction(), None);

        DeviceInputState::update_axis(&mut dev.stick_y, 0.75, Direction::Up, Direction::Down);
        assert_eq!(dev.active_direction(), Some(Direction::Up));

        // Still held above release threshold
        DeviceInputState::update_axis(&mut dev.stick_y, 0.4, Direction::Up, Direction::Down);
        assert_eq!(dev.active_direction(), Some(Direction::Up));

        // Drops below release threshold
        DeviceInputState::update_axis(&mut dev.stick_y, 0.2, Direction::Up, Direction::Down);
        assert_eq!(dev.active_direction(), None);

        let t0 = Instant::now();
        let mut repeat = RepeatState::default();
        assert_eq!(repeat.set(Some(Direction::Right), t0), Some(Direction::Right));
        assert_eq!(repeat.poll(t0 + Duration::from_millis(200)), None);
        assert_eq!(
            repeat.poll(t0 + REPEAT_DELAY),
            Some(Direction::Right)
        );
        assert_eq!(
            repeat.poll(t0 + REPEAT_DELAY + Duration::from_millis(50)),
            None
        );
        assert_eq!(
            repeat.poll(t0 + REPEAT_DELAY + REPEAT_RATE),
            Some(Direction::Right)
        );
    }
}
