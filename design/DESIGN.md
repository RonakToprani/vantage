# TV Home — Design

A custom, ad-free home screen and screensaver for the living-room Fire TV (TCL 55", AFTMD001, Fire OS 7.7.1.7). Status: **mockups for evaluation**. Nothing on the TV has been changed. See `IMPLEMENTATION.md` for the install plan and `previews/` for 1920x1080 renders.

## 1. Concept

**Sophisticated Frutiger Aero, after dark.** The optimism of the mid-2000s nature-tech look (glass, aqua light, soft horizons, friendly characters) but with the saturation and sugar removed: a deep teal-navy base, one aqua accent family, one warm highlight used sparingly, matte-dark glass with a single top gloss, and a quiet, premium typographic voice. The screen should feel like a well-made instrument that happens to be beautiful, not a theme.

The home screen answers four questions on arrival, in this order of visual weight:

1. **Something worth looking at** (the "something cool" module, different per direction)
2. **What time / what's it like outside** (clock, date, weather)
3. **What are my positions doing** (markets, placeholder tickers until the owner supplies theirs)
4. **What do I want to open** (apps & games row, Game Night first)

The screensaver answers one: the time, with weather as a footnote, drifting slowly so nothing burns in.

A small original companion, **Glim**, lives on the home screen and gives it the "console dashboard with a character" warmth the owner asked for, without borrowing any existing IP.

## 2. Principles (how we keep "AI slop" out, concretely)

| Rule | What it means in these files |
|---|---|
| One dominant element per screen | Home: the "cool" module (A: moon card, B: horizon light, C: the stage). Saver: the clock. Everything else steps down in size and contrast. |
| One accent family, one warm highlight | Accent is aqua `#4fd6e8` / `#1aa3bd` / teal `#2bb8a6`. Warm `#f2b86a` appears in exactly three places: Glim's core, the "Tonight" label (B), and the active-pane marker (C). Never on body text, never as a second accent. |
| No gradient text, no neon, no purple, no glows for their own sake | Gloss is a top-edge highlight on glass; the only "glow" is the sound-on dot and the LAN status LEDs, both 8 px. |
| No emoji, no brand marks | Apps are plain names plus original 24-px line glyphs at a single 1.7 stroke. Weather and moon are drawn. |
| Negative numbers are not red | A falling ticker is muted ink with a ▾ glyph; rising is aqua with ▴. Keeps the palette to one hue and reads for colour-blind viewers. |
| Real hierarchy, one type family | Hind (humanist, close to Frutiger) in 300/400/500/600. Light weight for the big numerals, medium for names, small caps with letter-spacing for section labels. No display face, no second family. |
| Consistent radii, spacing, light | Radius 20 px (cards, tiles, spines) and 12 px (glyph chips). Spacing on a 4 px grid, section gutters 64 px. Light comes from the top-left everywhere (gloss, glyph highlight, Glim's specular). |
| Copy is specific | "Clear after 9 PM. Jupiter rises in the east around 7:10" instead of "Discover tonight's sky". Placeholder data is labelled as such on screen. |
| Motion is scarce and cheap | Focus: 160 ms transform + 120 ms ring fade. Exactly one ambient layer per screen, switchable. Idle CPU near zero. |
| Structure encodes information | Spine numbers in C mark D-pad order; the "Recent" list is dated; no decorative dividers. |

## 3. Design system

### 3.1 Colour tokens (dark aero)

```
--bg-0  #06121b   page top          --ink-0  #eef7fa   primary text
--bg-1  #0b1a24   page middle       --ink-1  #b9cdd6   secondary text
--bg-2  #0e2733   page bottom       --ink-2  #7a94a1   labels, muted values
                                    --ink-3  #4f6873   hairlines, hints
--aqua       #4fd6e8   accent, focus ring, positive deltas
--aqua-deep  #1aa3bd   accent shade (glyph chips, bar bottoms)
--teal       #2bb8a6   aurora / status "good"
--warm       #f2b86a   the one warm highlight (Glim's core, Tonight label, pane marker)

--glass       rgba(14,38,52,.66)    card fill (B uses .72 over the scene)
--glass-edge  rgba(180,225,240,.16) 1 px border
--glass-top   rgba(255,255,255,.12) gloss highlight
```

Contrast: `ink-0` on `glass` over `bg-1` is about 13:1; `ink-2` labels about 4.6:1; `ink-3` is reserved for non-essential hints.

### 3.2 Type

Hind via Google Fonts, loaded non-blocking (`media="print" onload`), fallback `"Segoe UI", system-ui, sans-serif`. Istok Web or Source Sans 3 are acceptable substitutes if Hind's hinting looks soft on the panel.

Scale (1 rem = 16 px at 1920 wide; the page scales with `min(100vw/120, 100vh/67.5)` so other aspect ratios letterbox instead of reflowing):

| Role | Size | Weight | Notes |
|---|---|---|---|
| Saver clock | 16 rem (B: 12) | 300 | letter-spacing −.04em |
| Home clock | 5.6 rem (A) / 4.8 (B) / 3.6 (C) | 300 | AM/PM at 1.2–1.6 rem, ink-1 |
| Module title | 2.6–3.2 rem | 300 | the one large word per card |
| Tile name | 1.25–1.4 rem | 500 | |
| Body / lede | 1.15–1.25 rem | 400 | line-height 1.45, max 36 rem |
| Meta | .9–1 rem | 400 | ink-2 |
| Section label | .9–.95 rem | 500 | uppercase, letter-spacing .16em, ink-2 |
| Fact label | .85 rem | 500 | uppercase, letter-spacing .14em, ink-3 |

Numbers in columns use `font-variant-numeric: tabular-nums`.

### 3.3 Spacing and shape

Page gutter 64 px; card padding 24–32 px; tile gap 19 px; card radius 20 px; chip radius 12–14 px; pills 999 px. Focus ring sits 7 px outside the element: 4.5 px aqua border plus a 2 px white inset, so it reads from the sofa.

### 3.4 Glass and gloss recipe (no `backdrop-filter`)

```css
.card {
  background:
    linear-gradient(180deg, var(--glass-top) 0%, rgba(255,255,255,.03) 42%, rgba(255,255,255,0) 50%),
    var(--glass);
  border: 1px solid var(--glass-edge);
  box-shadow: inset 0 1px 0 rgba(255,255,255,.22), 0 1.2rem 2.4rem rgba(0,8,16,.45);
}
```

Three layers, all static: a top-half gloss that stops at 50 % (the classic aero "lit from above" edge), a translucent fill, a hairline edge plus a 1 px inner highlight. Depth comes from the shadow, which never animates. Glyph chips use a radial highlight at 35 % / 25 % to agree with the light direction.

### 3.5 Motion rules (performance budget is a hard requirement)

- Only `transform` and `opacity` animate. `will-change: transform` on the focused element only.
- Focus: `transform: translateY(-.5rem) scale(1.03)` over 160 ms; ring is a `::after` whose opacity fades in over 120 ms. The tile's shadow is static.
- Exactly **one** ambient compositor layer per screen (A: aurora band, B: water shimmer, C: light sweep), 48–70 s transform-only drift, toggled with `a`, removed on the TV if the Milestone 0 spike says so.
- Avatar idle: whole-SVG transform bob (one small layer); blink is a JS class toggle every 5.2 s; hop on select is a one-shot 420 ms transform. No per-frame SVG animation.
- Screensaver: a single `translate` drift over 9 minutes (burn-in safe); scene dims by opacity.
- Forbidden: `backdrop-filter`, filters on large layers, animated `box-shadow`, gradient animation, layout-affecting transitions (the classic "blade" width accordion was rejected for this reason), WebGL, video.
- Data widgets update text nodes on timers (weather 15 min, stocks 60 s in market hours) and never change layout size.
- Each file has `.lab` layers that are laptop-only previews; `?tv=1` or the Fire TV user agent removes them.

### 3.6 Sound design (all synthesised, Web Audio, off by default, `m` toggles)

- **move**: 60 ms sine, 1320 → 1180 Hz, gain .028. Airy, almost a breath.
- **select**: three partials (784, 1175, 1568 Hz) staggered 60 ms, the last a triangle at low gain: a soft chime with a bright tail.
- **back**: 120 ms sine falling 1046 → 740 Hz.
- **pane switch** (C only): a short rising fifth plus a high tick, slightly larger than move.
- **ambient pad**: four voices (triangle + sine, detuned ±4–5 cents) through a lowpass at 480–520 Hz whose cutoff is swept by a 0.045 Hz LFO, into a 460–500 ms feedback delay at 38–40 %. Chords change every 14 s with 1.4–1.6 s glides (A/C: D major 9 family; B: a lower A-minor-ish voicing for the lake). Bus gain .055. It is meant to sit under the room, not in it.
- All gains are low on purpose; final levels are set on the TV's own speakers.

## 4. Glim, the companion

An original character in the spirit of a 360-era dashboard avatar, without the human figure: a palm-sized drop of frosted aqua glass with two dark oval eyes and a warm ember at its core. The warm core is the one place the palette allows warmth, so Glim is literally the warmest thing on screen.

- **Form**: teardrop body (SVG path, radial gradient lit from top-left), a soft top gloss, a 1 px rim light, a floor shadow ellipse.
- **Idle**: slow bob (±3 px, 4.2 s), blink every ~5 s.
- **Reacts**: eyes track the focused tile (translate up to ±6 px); on select it hops once. In C it looks toward the active spine.
- **Screensaver**: sits dimmed at the edge (A) or on the pier (B); absent in C.
- **Later**: seasonal variants by changing two gradient stops; a sleep pose after long idle; a small "wave" on boot. Never speech bubbles, never notifications.

## 5. Novelty ideas, ranked

1. **Sky tonight** (A): moon phase computed from the date and drawn live; sunset / full dark; a one-line note on what is visible. Cheap, correct, changes every day, fits the aero "nature" theme. *Data: local computation + Open-Meteo daily sunrise/sunset; planet notes via a small client-side ephemeris (astronomy-engine, MIT) or a hand-curated monthly line.*
2. **Living lakehouse** (B): the whole background is a scene whose sky, water and sun/moon position follow the real clock (eight palette keyframes, interpolated once a minute), with weather hooks planned (cloud cover dims the sky, rain adds a few lines). The home screen looks different at breakfast and at midnight. *Data: clock + Open-Meteo current conditions.*
3. **Home glance** (C): LAN status at a glance: Game Night server ready, device count, Wi-Fi strength, ad hosts blocked today, 24 h latency pulse. Novel because no TV shows it, and it makes the ad-blocking visible. *Data: the existing LAN server exposes a small JSON (`arp -a` count, ping samples, Pi-hole summary API).*
4. **Tonight strip**: sunset, full dark, overnight low, moon name in one line (used in B and C). Cheap to add to any direction.
5. **Aurora tide** (considered, parked): aurora colour keyed to weather. Risks reading as a random gradient; kept only as the single ambient layer in A.
6. **Photo of the day** (rejected): needs network images, scaling and licensing; breaks the "no stock-photo vibe" rule.

## 6. Data sources (no/low cost)

| Need | Source | Cost / key | Notes |
|---|---|---|---|
| Weather, hourly, daily hi/lo, sunrise/sunset | **Open-Meteo** forecast API | free, no key, CORS enabled | `latitude/longitude` from the owner's city (Open-Meteo geocoding API, also free). Poll every 15 min. |
| Moon phase / illumination | local computation (synodic month) | none | Already in the mockups. |
| Planets / "what's up" | astronomy-engine (JS, MIT) on the LAN server or client | none | Or a hand-written monthly line to start. |
| Stock quotes | **Finnhub** (free tier: 60 calls/min, US equities, 15-min delayed on free) via the LAN server | key required, free | Keep the key on the server, expose `/quotes?syms=…`. Poll 60 s during market hours, otherwise show the close. |
| Stock quotes, fallback | Stooq CSV (delayed, no key) via the LAN server proxy | none | No CORS, so proxy. Twelve Data (800/day) is an alternative; Alpha Vantage's 25/day is too low. |
| Calendar (optional, later) | private ICS URL parsed on the LAN server, or Google Calendar API on the server | none / OAuth | Only if the owner wants "next up" on the home screen. |
| Network glance | LAN server: `arp -a` / `ping 1.1.1.1` / Pi-hole `api.php?summary` | none | Sample data in the mock. |
| Apps list & launch | Android `PackageManager` via a WebView JS bridge | none | Leanback launch intents; names shown as text, no brand art. |

**Personal data needed from the owner**: home city (or lat/long) for weather and sunset; the tickers to watch; whether a calendar should appear and which one; music taste for the pad (brighter / darker / none). Until provided, all three mockups show labelled placeholders (SPY, AAPL, NVDA, VTI; "54° partly cloudy"; a generic sky line).

## 7. The three directions, briefly

**A · Aero Nocturne.** Deep teal-navy glass under one slow aurora band and a static star field (one element, 48 radial gradients). Dominant: the Sky tonight card with the live moon. Apps in a single row with Glim at its head. The most "classic aero" of the three and the simplest to build. TV expectation: excellent; ~130 DOM nodes, one ambient layer, all animation compositor-only.

**B · Dusk Lakehouse.** A real scene: sky gradient, sun/moon disc, two hill paths, a lake with a reflection column and a single shimmer band; glass cards float at the right, apps sit on the water line, Glim sits on a pier under a lantern. Dominant: the horizon light. The warmest and most atmospheric; the scene is the novelty. TV expectation: very good; the scene repaints once a minute (five static layers), one ambient layer; the gradients are large but static. If the Milestone 0 spike shows the one-minute repaint costing a frame, pre-bake the eight sky keyframes as images.

**C · Panes.** Vertical-panel navigation, reimagined: four fixed-width glass spines (Now · Markets · Play · Home) and one stage. Switching panes crossfades pre-rendered layers and slides a warm marker; no layout animation (the classic width accordion was rejected on performance grounds). Dominant: the stage. The most "dashboard" of the three and the best at scaling to more content (every pane can grow). TV expectation: excellent for navigation; ~140 nodes with all panes mounted; inactive panes are `visibility:hidden` so they cost nothing; one ambient light sweep.

**Recommendation**: build **A** as the base (fastest to the Milestone 0 spike, fewest risks, strongest single idea), and carry two things over from the others: B's time-of-day palette keyframes as an optional background mode for A (the aurora band can shift with the hour at zero cost), and C's "Home glance" as a second card once the LAN server exposes the JSON. If the owner's reaction to B's scene is strong, B is the second choice; its main cost is design time on the scene, not performance.

## 8. Open questions for the owner

1. Which tickers (and how many: 4 fit a card, 6–8 fit C's Markets pane)?
2. Home city / ZIP for weather and sunset times?
3. Calendar on the home screen: yes or no? If yes, Google or an ICS link?
4. Music: keep the ambient pad as designed (slow, filtered, major-ninth), prefer something darker/minor, or no music by default with sounds only?
5. Glim: keep as a single character, or a small family to pick from?
6. Direction: A, B or C (or A with B's sky)?
