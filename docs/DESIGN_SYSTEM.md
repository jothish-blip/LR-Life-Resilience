# Design System — LR (Life & Resilience)

LR strictly enforces an **editorial, high-contrast black-and-white visual system**. Color is intentionally excluded so urgency is communicated through typography weight, icons, border thickness, and clear language—not alarming neon banners.

---

## 1. Monochromatic Palette (`Color.kt`, `Theme.kt`)

Dynamic Material You wallpaper tinting (`dynamicLightColorScheme` / `dynamicDarkColorScheme`) is **disabled** to guarantee strict monochrome consistency across all devices.

### Light Mode
- `background`: `#FFFFFF`
- `surface`: `#FFFFFF`
- `surfaceVariant` / `surfaceContainer`: `#F5F5F5`
- `surfaceContainerHigh`: `#EBEBEB`
- `onBackground` / `onSurface`: `#000000`
- `onSurfaceVariant`: `#525252`
- `secondary`: `#737373`
- `outline`: `#D4D4D4`
- `outlineVariant`: `#E5E5E5`
- `primary`: `#000000` (`onPrimary`: `#FFFFFF`)

### Dark Mode
- `background`: `#000000`
- `surface`: `#000000`
- `surfaceVariant` / `surfaceContainer`: `#121212`
- `surfaceContainerHigh`: `#1E1E1E`
- `onBackground` / `onSurface`: `#FFFFFF`
- `onSurfaceVariant`: `#D4D4D4`
- `secondary`: `#A3A3A3`
- `outline`: `#2E2E2E`
- `outlineVariant`: `#262626`
- `primary`: `#FFFFFF` (`onPrimary`: `#000000`)

---

## 2. Typography (`Type.kt`)

- **Primary Font**: Bundled local **Inter** (`app/src/main/res/font/inter.ttf`) for clear readability across Latin characters alongside native system fallback rendering for Telugu (`తెలుగు`) and Hindi (`हिन्दी`) scripts.
- **Hierarchy**:
  - `headlineLarge` (28sp SemiBold) — Hero prompts ("Check before you trust.")
  - `titleLarge` (20sp SemiBold) — Screen headers
  - `titleMedium` (16sp SemiBold) — Card & section titles
  - `bodyLarge` (15sp Regular, 22sp line height) — Guidance and explanations
  - `bodyMedium` (14sp Regular) — Supporting descriptions
  - `labelLarge` / `labelSmall` — Pill badges, risk tags, metadata timestamps

---

## 3. Risk Communication Without Color

Risk severity is represented through `LrRiskBadge` and `LrSurfaceCard` cues:
- **High Risk**: High-contrast inverted badge (`#000000` fill / `#FFFFFF` text in light mode; `#FFFFFF` fill / `#000000` text in dark mode), bold `2.dp` outline border, Warning/Error Material icon.
- **Caution / Needs Verification**: Strong outlined badge (`1.5.dp` border), Info/Help icon.
- **Likely Safe**: Subtle outlined badge (`1.dp` border), CheckCircle icon.

---

## 4. Layout, Navigation & Accessibility

- **5 Primary Destinations**: `Home`, `Analyze`, `Activity`, `Safety`, `Settings`.
- **Adaptive Chrome (`LrAppRoot`)**: Uses `NavigationBar` on compact phones and `NavigationRail` on medium/expanded screens (`WindowSizeClass`), with centered `widthIn(max = 720.dp)` content constraints on tablets.
- **Edge-to-Edge**: Enabled via `enableEdgeToEdge()` in `MainActivity` with proper `Scaffold` `WindowInsets`.
- **Touch Targets & Semantics**: Minimum `48.dp` interactive targets (`minimumInteractiveComponentSize()`), explicit `contentDescription` on icons, and `Modifier.testTag(...)` on primary UI controls.
- **Forbidden Elements**: Zero gradients, glowing shields, radar rings, fake telemetry counters, or red/yellow/green status badges.
