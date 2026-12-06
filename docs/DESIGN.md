# Merona — design direction

Not a mood board. Rules anyone can apply without asking.

## 1. The photograph is the interface

Merona is a camera and a darkroom, not a dashboard. Every screen's job is to get out of the
way of the image. If a UI element could be removed and the photo still be editable, it gets
removed or hidden until needed.

- Canvas: near-black, neutral, non-tinted (`#0A0A0B`), never pure black — pure black flattens
  the photo's shadow detail against the surround and makes the image look brighter than it is.
- No coloured chrome during editing. Accents live in controls, never behind the image.
- The image never sits on a card, never gets a shadow, never gets rounded corners except where
  cropping demands it.

## 2. Surfaces: matte canvas, glass tools

Two surface types only.

| surface | use | recipe |
|---|---|---|
| **canvas** | behind the photo | flat `#0A0A0B`, no elevation, no border |
| **glass** | floating toolbars, sheets, HUD | backdrop blur (RenderEffect, API 31+; alpha fallback below), 4–8% white overlay, 1px inset highlight at 10% white on the top edge only, radius 20–28dp |

- Glass is for *transient* chrome. Anything persistent (the gallery grid) is matte, not glass —
  glass everywhere reads as decoration, and it costs GPU on every frame.
- No gradient fills as decoration. A gradient is allowed only when it encodes something
  (a histogram, a tone curve, a colour ramp in HSL).
- Never a border *and* a shadow on the same element.

## 3. Motion

Three duration tiers, nothing else:

| tier | ms | easing | use |
|---|---|---|---|
| micro | 120 | `FastOutSlowIn` | press states, toggle, chip selection |
| standard | 220 | spring, damping 0.85, stiffness 400 | panel slide, tool switch, value settle |
| sheet | 380 | spring, damping 0.9 | bottom sheet, full-screen transitions |

- **No bounce on anything that changes the photo.** Sliders, crop handles and rotate dials must
  feel precise and stop dead. Bounce belongs to navigation, never to the edit.
- The image itself never animates a parameter change — the pixels are the feedback. Only the
  numeric readout and the slider thumb animate.
- Direct manipulation tracks the finger 1:1 with zero smoothing. Any inertia on a crop handle
  is a bug.
- Haptics: light tick on detent crossing (0°, 90°, whole EV/ISO stops), never on every slider
  tick.

## 4. Typography and numbers

- One family. Numerals must be tabular so values don't jitter while dragging.
- Every numeric control shows its value (`+0.35`, `ISO 400`, `1/125`), always, no tooltip needed.
- Labels are 11–12sp, uppercase, 0.08em tracking, 60% white. Values are 13–15sp, 100% white.
- No text over the image unless it is a value readout attached to a control.

## 5. Editing ergonomics (the part users actually judge)

- Double-tap any slider label resets that parameter to the preset/default value.
- Long-press a slider → fine mode, 10× precision, with a numeric scrub hint.
- Every destructive-sounding action is reversible; undo is one gesture away at all times.
- Copy/paste edits is a first-class verb, reachable in two taps from anywhere in the grid.
- Loading states are honest: if a full-res render takes 300ms, show the proxy and a subtle
  progress, never a spinner over a blurred placeholder that lies about the result.

## 6. Anti-slop rules (non-negotiable)

Reject on sight:

- Purple-to-blue "AI" gradients, glassmorphism used as a personality, floating orbs, glow.
- Emoji as iconography. Mixed icon families. Filled and outlined icons in the same row.
- Cards with shadow *and* border *and* rounded corners *and* a gradient header.
- Centred hero text, "Welcome to Merona ✨", empty states with a mascot.
- Placeholder copy left in a shipped build. Lorem ipsum, "John Doe", "0 items" in a mock font.
- Animations over 400ms, or any animation that delays the user's next action.
- Settings screens that exist to look full.

## 7. Colour

- The only saturation in the UI comes from the photo. UI accents are one hue, low chroma.
- Preset thumbnails are the exception — they show the look, and that is the point.
- Contrast: body text ≥ 7:1 on canvas, labels ≥ 4.5:1. Nothing at 3:1 "for elegance".

## 8. Android specifics

- 44dp minimum touch target, 8dp spacing grid, 16dp gutters.
- Edge-to-edge, transparent system bars, `WindowInsets` respected — a photo app that letterboxes
  inside gesture bars looks unfinished immediately.
- Respect `FontScale` and `Reduce motion` (system animator duration scale 0 → all tiers collapse
  to an instant swap, no exceptions).
- Landscape: the camera and editor must both work; do not lock orientation.
