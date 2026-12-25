use crate::{Burrow, Reply};
use anyhow::anyhow;
use burrow_core::model::WarnLevel;
use burrow_core::ssh::{self, AppEvent, SessState, TermCmd, TermSession};
use burrow_core::{cmd_history, persist, record, term};
use parking_lot::Mutex;
use std::sync::mpsc::Sender;
use std::sync::Arc;

const DEFAULT_FG: i32 = -1;
const DEFAULT_BG: i32 = -2;
const RGB: i32 = 0x0100_0000;

const BOLD: u8 = 1;
const ITALIC: u8 = 2;
const UNDERLINE: u8 = 4;
const DIM: u8 = 8;
const INVERSE: u8 = 16;
const WIDE: u8 = 32;

const APP_CURSOR: i32 = 1;
const BRACKETED: i32 = 2;
const ALTERNATE: i32 = 4;
const MOUSE: i32 = 8;
const HIDDEN_CURSOR: i32 = 16;

#[uniffi::export(with_foreign)]
pub trait Watcher: Send + Sync {
    fn updated(&self);
}

#[derive(Clone, PartialEq, uniffi::Enum)]
pub enum Link {
    Connecting,
    Connected,
    Closed { why: String },
}

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum TermKey {
    Enter,
    Tab,
    Escape,
    Backspace,
    Delete,
    Insert,
    Up,
    Down,
    Left,
    Right,
    Home,
    End,
    PageUp,
    PageDown,
    F1,
    F2,
    F3,
    F4,
    F5,
    F6,
    F7,
    F8,
    F9,
    F10,
    F11,
    F12,
}

#[derive(Clone, Copy, Default, uniffi::Record)]
pub struct Held {
    pub ctrl: bool,
    pub alt: bool,
    pub shift: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct CommandBlock {
    pub line: i64,
    pub output: i64,
    pub end: Option<i64>,
    pub command: String,
    pub summary: String,
    pub failed: bool,
    pub running: bool,
}

#[derive(Clone, Copy, uniffi::Record)]
pub struct Spot {
    pub line: i64,
    pub column: u32,
}

#[derive(Clone, uniffi::Record)]
pub struct Match {
    pub line: i64,
    pub column: u32,
    pub length: u32,
}

#[derive(Clone, uniffi::Record)]
pub struct KeptTerminal {
    pub name: String,
    pub attached: bool,
    pub windows: u32,
    pub created: String,
    pub command: String,
}

#[derive(Default)]
struct Search {
    asked: String,
    read: term::Searched,
    hits: Vec<(usize, u16, u16)>,
}

#[derive(uniffi::Object)]
pub struct Terminal {
    burrow: Arc<Burrow>,
    host_id: String,
    tmux: Option<String>,
    watcher: Arc<dyn Watcher>,
    session: Mutex<Arc<TermSession>>,
    size: Mutex<(u16, u16)>,
    search: Mutex<Search>,
}

fn color(c: vt100::Color, default: i32, bold: bool) -> i32 {
    match c {
        vt100::Color::Default => default,
        vt100::Color::Idx(i) if bold && i < 8 && default == DEFAULT_FG => i as i32 + 8,
        vt100::Color::Idx(i) => i as i32,
        vt100::Color::Rgb(r, g, b) => RGB | (r as i32) << 16 | (g as i32) << 8 | b as i32,
    }
}

struct Run {
    start: u16,
    cells: u16,
    fg: i32,
    bg: i32,
    style: u8,
    text: Vec<u16>,
}

fn put(out: &mut Vec<u8>, v: i32) {
    out.extend_from_slice(&v.to_le_bytes());
}

fn put_short(out: &mut Vec<u8>, v: u16) {
    out.extend_from_slice(&v.to_le_bytes());
}

fn row_runs(screen: &vt100::Screen, r: u16, cols: u16) -> Vec<Run> {
    let mut runs: Vec<Run> = vec![];
    let mut c = 0;
    while c < cols {
        let Some(cell) = screen.cell(r, c) else { break };
        if cell.is_wide_continuation() {
            c += 1;
            continue;
        }
        let cells = if cell.is_wide() { 2 } else { 1 };
        let text = cell.contents();
        let fg = color(cell.fgcolor(), DEFAULT_FG, cell.bold());
        let bg = color(cell.bgcolor(), DEFAULT_BG, false);
        let mut style = 0;
        for (on, bit) in [(cell.bold(), BOLD), (cell.italic(), ITALIC), (cell.underline(), UNDERLINE), (cell.dim(), DIM), (cell.inverse(), INVERSE)] {
            style |= if on { bit } else { 0 };
        }
        let simple = cells == 1 && (text.is_empty() || (text.len() == 1 && text.is_ascii()));
        if !simple {
            style |= WIDE;
        }
        let blank = text.is_empty() || text == " ";
        let plain = blank && bg == DEFAULT_BG && style & (UNDERLINE | INVERSE) == 0;
        match runs.last_mut().filter(|l| simple && l.style == style && l.bg == bg && (l.fg == fg || plain) && l.start + l.cells == c) {
            Some(l) => {
                l.cells += 1;
                l.text.push(text.bytes().next().unwrap_or(b' ') as u16);
            }
            None if plain => {}
            None => runs.push(Run { start: c, cells, fg, bg, style, text: if text.is_empty() { vec![b' ' as u16] } else { text.encode_utf16().collect() } }),
        }
        c += cells;
    }
    for run in &mut runs {
        if run.bg == DEFAULT_BG && run.style & (UNDERLINE | INVERSE | WIDE) == 0 {
            while run.text.len() > 1 && run.text.last() == Some(&(b' ' as u16)) {
                run.text.pop();
                run.cells -= 1;
            }
        }
    }
    runs
}

fn draw(p: &term::Parser, live: bool) -> Vec<u8> {
    let screen = p.screen();
    let (rows, cols) = (screen.size().0.get(), screen.size().1.get());
    let (row, col) = screen.cursor_position();
    let back = screen.scrollback();
    let mut flags = 0;
    for (on, bit) in [
        (screen.application_cursor(), APP_CURSOR),
        (screen.bracketed_paste(), BRACKETED),
        (screen.alternate_screen(), ALTERNATE),
        (screen.mouse_protocol_mode() != vt100::MouseProtocolMode::None, MOUSE),
        (screen.hide_cursor() || !live, HIDDEN_CURSOR),
    ] {
        flags |= if on { bit } else { 0 };
    }
    let first = p.callbacks().gone + screen.scrollback_len() - back;
    let mut out = Vec::with_capacity(rows as usize * 96);
    for v in [rows as i32, cols as i32, row as i32 + back as i32, col as i32, back as i32, screen.scrollback_len() as i32, flags, first as i32] {
        put(&mut out, v);
    }
    for r in 0..rows {
        let runs = row_runs(screen, r, cols);
        put_short(&mut out, runs.len() as u16);
        for run in runs {
            put_short(&mut out, run.start);
            put_short(&mut out, run.cells);
            put(&mut out, run.fg);
            put(&mut out, run.bg);
            put_short(&mut out, run.style as u16);
            put_short(&mut out, run.text.len() as u16);
            for unit in run.text {
                put_short(&mut out, unit);
            }
        }
    }
    out
}

fn key_text(key: TermKey, held: Held, app_cursor: bool) -> String {
    let more = 1 + held.shift as u8 + 2 * held.alt as u8 + 4 * held.ctrl as u8;
    let arrow = |ch: char| match (more, app_cursor) {
        (1, true) => format!("\x1bO{ch}"),
        (1, false) => format!("\x1b[{ch}"),
        _ => format!("\x1b[1;{more}{ch}"),
    };
    let tilde = |n: u8| if more == 1 { format!("\x1b[{n}~") } else { format!("\x1b[{n};{more}~") };
    let early = |ch: char| if more == 1 { format!("\x1bO{ch}") } else { format!("\x1b[1;{more}{ch}") };
    match key {
        TermKey::Enter if held.alt => "\x1b\r".into(),
        TermKey::Enter => "\r".into(),
        TermKey::Tab if held.shift => "\x1b[Z".into(),
        TermKey::Tab => "\t".into(),
        TermKey::Escape => "\x1b".into(),
        TermKey::Backspace if held.ctrl => "\x17".into(),
        TermKey::Backspace if held.alt => "\x1b\x7f".into(),
        TermKey::Backspace => "\x7f".into(),
        TermKey::Delete => tilde(3),
        TermKey::Insert => tilde(2),
        TermKey::Up => arrow('A'),
        TermKey::Down => arrow('B'),
        TermKey::Right => arrow('C'),
        TermKey::Left => arrow('D'),
        TermKey::Home => arrow('H'),
        TermKey::End => arrow('F'),
        TermKey::PageUp => tilde(5),
        TermKey::PageDown => tilde(6),
        TermKey::F1 => early('P'),
        TermKey::F2 => early('Q'),
        TermKey::F3 => early('R'),
        TermKey::F4 => early('S'),
        TermKey::F5 => tilde(15),
        TermKey::F6 => tilde(17),
        TermKey::F7 => tilde(18),
        TermKey::F8 => tilde(19),
        TermKey::F9 => tilde(20),
        TermKey::F10 => tilde(21),
        TermKey::F11 => tilde(23),
        TermKey::F12 => tilde(24),
    }
}

fn with_held(text: &str, held: Held) -> String {
    let mut out = String::new();
    for c in text.chars() {
        if held.alt {
            out.push('\x1b');
        }
        let c = if held.shift { c.to_uppercase().next().unwrap_or(c) } else { c };
        out.push(match c.to_ascii_uppercase() {
            ' ' | '@' | '2' if held.ctrl => '\0',
            '/' | '-' | '_' if held.ctrl => '\x1f',
            '?' if held.ctrl => '\x7f',
            u @ 'A'..='_' if held.ctrl => (u as u8 & 0x1f) as char,
            _ => c,
        });
    }
    out
}

impl Terminal {
    fn now(&self) -> Arc<TermSession> {
        self.session.lock().clone()
    }

    fn type_in(&self, data: impl Into<Vec<u8>>) {
        let s = self.now();
        s.parser.lock().screen_mut().set_scrollback(0);
        s.send(data);
    }

    fn remember(&self) {
        let on = self.burrow.vault.lock().settings.remember_commands;
        let s = self.now();
        if !on || s.state() != SessState::Connected {
            return;
        }
        let line = {
            let mut p = s.parser.lock();
            p.screen_mut().set_scrollback(0);
            if p.screen().alternate_screen() {
                return;
            }
            term::input_line(p.screen())
        };
        let mut g = self.burrow.commands.lock();
        g.record(&self.host_id, &line);
        g.save();
    }
}

fn spawn(burrow: &Burrow, host_id: &str, (cols, rows): (u16, u16), tmux: &Option<String>, watcher: &Arc<dyn Watcher>, carry: Option<term::Parser>) -> Reply<Arc<TermSession>> {
    let (h, v) = burrow.host(host_id)?;
    let events: Sender<AppEvent> = burrow.events.lock().clone();
    let (watcher, back) = (watcher.clone(), v.settings.scrollback);
    let _in = burrow.rt.enter();
    Ok(ssh::spawn_session(burrow.rt.handle(), h, v, cols, rows, back, events, move || watcher.updated(), false, tmux.clone(), carry))
}

#[uniffi::export]
impl Burrow {
    pub fn open_terminal(self: Arc<Self>, host_id: String, cols: u16, rows: u16, keep: Option<String>, watcher: Arc<dyn Watcher>) -> Reply<Arc<Terminal>> {
        let tmux = keep.map(|n| if n.is_empty() { persist::new_name() } else { n });
        let session = spawn(&self, &host_id, (cols, rows), &tmux, &watcher, None)?;
        Ok(Arc::new(Terminal { burrow: self, host_id, tmux, watcher, session: Mutex::new(session), size: Mutex::new((cols, rows)), search: Default::default() }))
    }
}

#[uniffi::export]
impl Terminal {
    pub fn id(&self) -> u64 {
        self.now().id
    }

    pub fn host_id(&self) -> String {
        self.host_id.clone()
    }

    pub fn kept_as(&self) -> Option<String> {
        self.tmux.clone()
    }

    pub fn link(&self) -> Link {
        match self.now().state() {
            SessState::Connecting => Link::Connecting,
            SessState::Connected => Link::Connected,
            SessState::Closed(why) => Link::Closed { why },
        }
    }

    pub fn frame(&self) -> Vec<u8> {
        let s = self.now();
        let live = s.state() == SessState::Connected;
        let p = s.parser.lock();
        draw(&p, live)
    }

    pub fn output_bytes(&self) -> u64 {
        self.now().output_bytes.load(std::sync::atomic::Ordering::Relaxed)
    }

    pub fn resize(&self, cols: u16, rows: u16) {
        let mut size = self.size.lock();
        if *size == (cols, rows) {
            return;
        }
        *size = (cols, rows);
        let s = self.now();
        let (r, c) = term::size(rows, cols);
        {
            let mut p = s.parser.lock();
            let back = p.screen().scrollback();
            p.screen_mut().set_size(r, c);
            p.screen_mut().set_scrollback(back);
        }
        let _ = s.tx.send(TermCmd::Resize(c.get(), r.get()));
    }

    pub fn write(&self, text: String, held: Held) {
        if matches!(self.now().state(), SessState::Closed(_)) {
            return;
        }
        let text = text.replace("\r\n", "\r").replace('\n', "\r");
        if text.contains('\r') {
            self.remember();
        }
        self.type_in(with_held(&text, held));
    }

    pub fn press(&self, key: TermKey, held: Held) -> Reply<()> {
        if key == TermKey::Enter {
            if matches!(self.now().state(), SessState::Closed(_)) {
                return self.reconnect();
            }
            self.remember();
        }
        let app_cursor = self.now().parser.lock().screen().application_cursor();
        self.type_in(key_text(key, held, app_cursor));
        Ok(())
    }

    pub fn paste(&self, text: String) {
        let clean = term::clean_paste(&text);
        let bracketed = self.now().parser.lock().screen().bracketed_paste();
        self.type_in(if bracketed { format!("\x1b[200~{clean}\x1b[201~") } else { clean });
    }

    pub fn risks(&self) -> Vec<String> {
        let (h, v) = match self.burrow.host(&self.host_id) {
            Ok(found) => found,
            Err(_) => return vec![],
        };
        let on = match v.settings.warn_commands {
            WarnLevel::Off => false,
            WarnLevel::Production => h.production,
            WarnLevel::All => true,
        };
        let s = self.now();
        let p = s.parser.lock();
        if !on || p.screen().alternate_screen() {
            return vec![];
        }
        let line = term::input_line(p.screen());
        burrow_core::danger::check(&burrow_core::danger::strip_prompt(&line)).into_iter().map(String::from).collect()
    }

    pub fn typed_command(&self) -> Option<String> {
        cmd_history::command_from_line(&term::input_line(self.now().parser.lock().screen()))
    }

    pub fn suggestion(&self) -> Option<String> {
        if !self.burrow.vault.lock().settings.suggest_commands {
            return None;
        }
        let s = self.now();
        let typed = {
            let p = s.parser.lock();
            if p.screen().alternate_screen() || p.screen().scrollback() > 0 {
                return None;
            }
            term::typed_so_far(p.screen())?
        };
        let whole = self.burrow.commands.lock().suggest(&self.host_id, &typed)?;
        Some(whole[typed.len()..].to_string())
    }

    pub fn scroll_to(&self, rows_back: u32) {
        self.now().parser.lock().screen_mut().set_scrollback(rows_back as usize);
    }

    pub fn wheel(&self, up: bool, times: u32, column: u32, row: u32) {
        let s = self.now();
        let (mouse, sgr, app) = {
            let p = s.parser.lock();
            let screen = p.screen();
            (screen.mouse_protocol_mode() != vt100::MouseProtocolMode::None, screen.mouse_protocol_encoding() == vt100::MouseProtocolEncoding::Sgr, screen.application_cursor())
        };
        let button = if up { 64 } else { 65 };
        let one = match (mouse, sgr) {
            (true, true) => format!("\x1b[<{button};{};{}M", column + 1, row + 1).into_bytes(),
            (true, false) => vec![0x1b, b'[', b'M', 32 + button as u8, 33 + column.min(222) as u8, 33 + row.min(222) as u8],
            _ => key_text(if up { TermKey::Up } else { TermKey::Down }, Held::default(), app).into_bytes(),
        };
        s.send(one.repeat(times.min(20) as usize));
    }

    pub fn click(&self, column: u32, row: u32) -> bool {
        let s = self.now();
        let (mode, sgr) = {
            let p = s.parser.lock();
            (p.screen().mouse_protocol_mode(), p.screen().mouse_protocol_encoding() == vt100::MouseProtocolEncoding::Sgr)
        };
        if mode == vt100::MouseProtocolMode::None {
            return false;
        }
        let release = mode != vt100::MouseProtocolMode::Press;
        if sgr {
            s.send(format!("\x1b[<0;{};{}M", column + 1, row + 1));
            if release {
                s.send(format!("\x1b[<0;{};{}m", column + 1, row + 1));
            }
        } else {
            let at = [33 + column.min(222) as u8, 33 + row.min(222) as u8];
            s.send(vec![0x1b, b'[', b'M', 32, at[0], at[1]]);
            if release {
                s.send(vec![0x1b, b'[', b'M', 35, at[0], at[1]]);
            }
        }
        true
    }

    pub fn link_at(&self, row: u32, column: u32) -> Option<String> {
        let s = self.now();
        let p = s.parser.lock();
        let (rows, cols) = (p.screen().size().0.get(), p.screen().size().1.get());
        (row < rows as u32 && column < cols as u32).then(|| term::link_at(p.screen(), row as u16, column as u16, rows, cols)).flatten()
    }

    pub fn local_port_of(&self, link: String) -> Option<u16> {
        term::local_url(&link).map(|(port, _)| port)
    }

    pub fn new_ports(&self) -> Vec<u16> {
        if !self.burrow.vault.lock().settings.offer_forwards {
            return vec![];
        }
        std::mem::take(&mut self.now().observer.lock().ports)
    }

    pub fn text_of(&self, from: Spot, to: Spot) -> String {
        let (a, b) = if (from.line, from.column) <= (to.line, to.column) { (from, to) } else { (to, from) };
        term::text_between(&mut self.now().parser.lock(), (a.line.max(0) as usize, a.column as u16), (b.line.max(0) as usize, b.column as u16))
    }

    pub fn word_at(&self, spot: Spot) -> Vec<Spot> {
        let s = self.now();
        let mut p = s.parser.lock();
        let cols = p.screen().size().1.get();
        let line: Vec<char> = term::text_between(&mut p, (spot.line.max(0) as usize, 0), (spot.line.max(0) as usize, cols)).chars().collect();
        let part = |c: char| !c.is_whitespace() && !"\"'`()[]{}<>|;,".contains(c);
        let at = spot.column as usize;
        if !line.get(at).copied().is_some_and(part) {
            return vec![Spot { column: spot.column, ..spot }, Spot { column: spot.column + 1, ..spot }];
        }
        let mut from = at;
        while from > 0 && part(line[from - 1]) {
            from -= 1;
        }
        let mut to = at;
        while to < line.len() && part(line[to]) {
            to += 1;
        }
        vec![Spot { column: from as u32, ..spot }, Spot { column: to as u32, ..spot }]
    }

    pub fn everything(&self) -> String {
        self.now().text_with_scrollback(20_000)
    }

    pub fn find(&self, text: String) -> Vec<Match> {
        let mut search = self.search.lock();
        if text.is_empty() {
            *search = Search::default();
            return vec![];
        }
        if search.asked != text {
            *search = Search { asked: text.clone(), ..Default::default() };
        }
        let hits = std::mem::take(&mut search.hits);
        let s = self.now();
        let mut p = s.parser.lock();
        let back = p.screen().scrollback();
        let (hits, _) = term::search_on(&mut p, &text, &mut search.read, hits);
        p.screen_mut().set_scrollback(back);
        search.hits = hits;
        search.hits.iter().map(|(line, column, length)| Match { line: *line as i64, column: *column as u32, length: *length as u32 }).collect()
    }

    pub fn blocks(&self) -> Vec<CommandBlock> {
        let s = self.now();
        let p = s.parser.lock();
        p.callbacks()
            .marks
            .all
            .iter()
            .map(|b| CommandBlock {
                line: b.line as i64,
                output: b.output as i64,
                end: b.end.map(|e| e as i64),
                command: b.command.clone(),
                summary: b.summary(),
                failed: b.failed(),
                running: b.end.is_none(),
            })
            .collect()
    }

    pub fn output_of(&self, line: i64) -> String {
        let s = self.now();
        let mut p = s.parser.lock();
        let block = p.callbacks().marks.all.iter().find(|b| b.line as i64 == line).cloned();
        block.map(|b| term::output_of(&mut p, &b)).unwrap_or_default()
    }

    pub fn folder(&self) -> Option<String> {
        self.now().cwd()
    }

    pub fn is_recording(&self) -> bool {
        self.now().recorder.lock().is_some()
    }

    pub fn start_recording(&self) -> Reply<()> {
        Ok(record::start(&self.now())?)
    }

    pub fn stop_recording(&self) -> Option<String> {
        record::stop(&self.now()).map(|p| p.to_string_lossy().to_string())
    }

    pub fn reconnect(&self) -> Reply<()> {
        let mut now = self.session.lock();
        let _ = now.tx.send(TermCmd::Close);
        let carry = term::carry_over(&now);
        *now = spawn(&self.burrow, &self.host_id, *self.size.lock(), &self.tmux, &self.watcher, Some(carry))?;
        *self.search.lock() = Search::default();
        Ok(())
    }

    pub fn hang_up(&self) {
        let _ = record::stop(&self.now());
        let _ = self.now().tx.send(TermCmd::Close);
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn kept_terminals(&self, host_id: String) -> Reply<Vec<KeptTerminal>> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            Ok(persist::list(&h, &v).await?.into_iter().map(|k| KeptTerminal { name: k.name, attached: k.attached, windows: k.windows, created: k.created, command: k.command }).collect())
        })
        .await
    }

    pub async fn end_kept_terminal(&self, host_id: String, name: String) -> Reply<()> {
        let (h, v) = self.host(&host_id)?;
        if name.is_empty() {
            return Err(anyhow!("Choose a terminal").into());
        }
        self.run(async move { persist::end(&h, &v, &name).await }).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn screen(text: &str) -> term::Parser {
        let mut p = term::parser(4, 20, 100);
        p.process(text.as_bytes());
        p
    }

    fn runs(text: &str) -> Vec<(u16, u16, i32, i32, u8, String)> {
        let p = screen(text);
        row_runs(p.screen(), 0, 20).into_iter().map(|r| (r.start, r.cells, r.fg, r.bg, r.style, String::from_utf16_lossy(&r.text))).collect()
    }

    #[test]
    fn equal_cells_travel_as_one_run() {
        assert_eq!(runs("ls -la"), [(0, 6, DEFAULT_FG, DEFAULT_BG, 0, "ls -la".into())]);
        assert_eq!(runs("a\x1b[31mb\x1b[0m"), [(0, 1, DEFAULT_FG, DEFAULT_BG, 0, "a".into()), (1, 1, 1, DEFAULT_BG, 0, "b".into())]);
        assert!(runs("").is_empty());
    }

    #[test]
    fn bold_colors_are_bright_and_true_colors_are_marked() {
        assert_eq!(runs("\x1b[1;32mok")[0].2, 10);
        assert_eq!(runs("\x1b[38;2;1;2;3mx")[0].2, RGB | 0x010203);
    }

    #[test]
    fn wide_letters_stand_alone() {
        let r = runs("a\u{4f60}b");
        assert_eq!(r.iter().map(|r| (r.0, r.1, r.5.as_str())).collect::<Vec<_>>(), [(0, 1, "a"), (1, 2, "\u{4f60}"), (3, 1, "b")]);
        assert_eq!(r[1].4 & WIDE, WIDE);
    }

    #[test]
    fn colored_blanks_are_kept() {
        assert_eq!(runs("\x1b[44m   \x1b[0m"), [(0, 3, DEFAULT_FG, 4, 0, "   ".into())]);
    }

    #[test]
    fn a_frame_says_its_size_and_place() {
        let bytes = draw(&screen("hello\r\nyou"), true);
        let int = |i: usize| i32::from_le_bytes(bytes[i * 4..i * 4 + 4].try_into().unwrap());
        assert_eq!((int(0), int(1), int(2), int(3)), (4, 20, 1, 3));
        assert_eq!((int(4), int(5), int(6), int(7)), (0, 0, 0, 0));
        assert_eq!(u16::from_le_bytes([bytes[32], bytes[33]]), 1);
    }

    #[test]
    fn keys_send_what_shells_expect() {
        let none = Held::default();
        assert_eq!(key_text(TermKey::Up, none, false), "\x1b[A");
        assert_eq!(key_text(TermKey::Up, none, true), "\x1bOA");
        assert_eq!(key_text(TermKey::Left, Held { ctrl: true, ..none }, true), "\x1b[1;5D");
        assert_eq!(key_text(TermKey::Tab, Held { shift: true, ..none }, false), "\x1b[Z");
        assert_eq!(key_text(TermKey::PageUp, none, false), "\x1b[5~");
    }

    #[test]
    fn held_keys_change_letters() {
        let ctrl = Held { ctrl: true, ..Default::default() };
        assert_eq!(with_held("c", ctrl), "\x03");
        assert_eq!(with_held("[", ctrl), "\x1b");
        assert_eq!(with_held(" ", ctrl), "\0");
        assert_eq!(with_held("b", Held { alt: true, ..Default::default() }), "\x1bb");
        assert_eq!(with_held("zażółć", Held::default()), "zażółć");
    }
}
