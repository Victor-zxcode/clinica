---
name: "Micro-ClinicPlus Medical System"
description: "Light Blue Medical & Ice Blue design system for Micro-ClinicPlus, a corporate medical management, smart scheduling, LGPD-compliant electronic health record, and physician payout platform."
---

## Overview

Micro-ClinicPlus is a clinical and administrative web platform built for medical receptionists, physicians, and clinic administrators. The interface projects clinical precision, calm authority, and regulatory trust (LGPD and RBAC). Drawing from a **Corporate / Modern** aesthetic in a crisp light-mode Ice Blue palette, it pairs generous breathing room with high-contrast Deep Slate typography so clinicians and receptionists can scan dense schedules, patient allergies, and financial ledgers without visual fatigue.

## Colors

The palette preserves the exact **Light Blue Medical & Ice Blue** brand tokens requested for Micro-ClinicPlus, paired with contrast-verified tonal steps for accessible text and status badges:

- **Soft Ocean Blue (`#0284C7`) & Sky Highlight (`#38BDF8`):** Brand primary accents for active navigation indicators, focus rings, chart bars, and interactive highlights. For text-bearing primary buttons with `#FFFFFF` labels, `primary` uses the deeper `#006398` tone from the `#0284C7` tonal spread to guarantee WCAG AA (4.5:1) contrast.
- **Cyan Teal (`#06B6D4`) & Ice Tint (`#E0F2FE`):** Secondary accents for LGPD consent callout cards, informational banners, and secondary tags.
- **Ice Blue & Off-White Surfaces (`#F0F9FF`, `#F8FAFC`, `#FFFFFF`):** Layered clinical surfaces with Pure White cards floating over an Ice Blue canvas.
- **Semantic Statuses (`#10B981`, `#F59E0B`, `#EF4444`):** Reserved strictly for appointment and compliance states (*Confirmado*, *Pendente*, *Cancelado* / *Alergias*), paired with deep accessible text tones on soft tinted surfaces.

```yaml
colors:
  soft-ocean-blue: "#0284C7"
  sky-highlight: "#38BDF8"
  cyan-teal: "#06B6D4"
  ice-tint: "#E0F2FE"
  ice-ground: "#F0F9FF"
  off-white: "#F8FAFC"
  pure-white: "#FFFFFF"
  dark-navy: "#0F172A"
  deep-slate: "#1E293B"
  status-confirmed: "#10B981"
  confirmed-surface: "#BEFFDB"
  on-confirmed-surface: "#005236"
  status-pending: "#F59E0B"
  pending-surface: "#FFEEDE"
  on-pending-surface: "#653E00"
  status-cancelled: "#EF4444"
  cancelled-surface: "#FFEDEB"
  on-cancelled-surface: "#930013"
  light:
    primary: "#006398"
    on-primary: "#FFFFFF"
    primary-container: "#E0F2FE"
    on-primary-container: "#003351"
    secondary: "#00687A"
    on-secondary: "#FFFFFF"
    secondary-container: "#D8F6FF"
    on-secondary-container: "#003640"
    surface: "#F0F9FF"
    surface-dim: "#E9F1FC"
    surface-bright: "#F8FAFC"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#F8FAFC"
    surface-container: "#F0F9FF"
    surface-container-high: "#E0F2FE"
    on-surface: "#0F172A"
    on-surface-variant: "#3F4850"
    outline: "#707881"
    outline-variant: "#DBE3EE"
    error: "#B91A24"
    on-error: "#FFFFFF"
  dark:
    primary: "#93CCFF"
    on-primary: "#003351"
    primary-container: "#004B73"
    on-primary-container: "#CCE5FF"
    secondary: "#4CD7F6"
    on-secondary: "#003640"
    secondary-container: "#004E5C"
    on-secondary-container: "#ACEDFF"
    surface: "#0F172A"
    surface-dim: "#0B1120"
    surface-bright: "#1E293B"
    surface-container-lowest: "#0F172A"
    surface-container-low: "#141C24"
    surface-container: "#1E293B"
    surface-container-high: "#293139"
    on-surface: "#F8FAFC"
    on-surface-variant: "#BEC6E0"
    outline: "#89929B"
    outline-variant: "#3F4850"
    error: "#FFB3AD"
    on-error: "#68000A"
```

## Typography

Typography pairs **Wix Madefor Display** for crisp, geometric clinical headings with **Lato** for body copy, form labels, and data tables, and **Spline Sans Mono** for tabular medical codes (`CID-10`), `CPF`, currency (`R$`), and schedule timestamps. All numeric metrics and table figures use `tabular-nums`.

```yaml
typography:
  display-lg:
    fontFamily: "Wix Madefor Display"
    fontSize: 36px
    fontWeight: 700
    lineHeight: 44px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Wix Madefor Display"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 36px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Wix Madefor Display"
    fontSize: 24px
    fontWeight: 700
    lineHeight: 32px
    letterSpacing: -0.25px
  headline-md:
    fontFamily: "Wix Madefor Display"
    fontSize: 20px
    fontWeight: 600
    lineHeight: 28px
    letterSpacing: 0px
  title-lg:
    fontFamily: "Wix Madefor Display"
    fontSize: 18px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: 0px
  title-md:
    fontFamily: "Lato"
    fontSize: 16px
    fontWeight: 700
    lineHeight: 24px
    letterSpacing: 0px
  body-lg:
    fontFamily: "Lato"
    fontSize: 16px
    fontWeight: 400
    lineHeight: 24px
    letterSpacing: 0px
  body-md:
    fontFamily: "Lato"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Lato"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0.1px
  label-lg:
    fontFamily: "Lato"
    fontSize: 14px
    fontWeight: 700
    lineHeight: 20px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "Lato"
    fontSize: 12px
    fontWeight: 700
    lineHeight: 16px
    letterSpacing: 0.25px
  label-sm:
    fontFamily: "Lato"
    fontSize: 11px
    fontWeight: 700
    lineHeight: 14px
    letterSpacing: 0.4px
  mono-md:
    fontFamily: "Spline Sans Mono"
    fontSize: 13px
    fontWeight: 500
    lineHeight: 18px
    letterSpacing: 0px
```

## Layout & Spacing

Micro-ClinicPlus uses a **persistent left navigation sidebar (`256px` on desktop, collapsible drawer on mobile)** paired with a fluid main workspace (`max-w-7xl`) over the `#F0F9FF` Ice Blue ground. A strict `4px` / `8px` spacing scale structures all grids, card padding, and form gutters.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 16px
  gutter-lg: 24px
  gutter-xl: 32px
  section: 40px
  page-margin: 24px
```

## Elevation & Depth

Cards and containers use Pure White (`#FFFFFF`) surfaces with subtle `1px` `outline-variant` (`#DBE3EE`) borders and soft ocean-tinted ambient shadows (`0 4px 16px rgba(2, 132, 199, 0.08)`). Interactive modals and dropdowns step up slightly in shadow depth without heavy drop shadows or backdrop-blur glassmorphism.

## Shapes

Corners are cleanly rounded to feel approachable yet clinical: `8px` (`DEFAULT`) for inputs, buttons, and table rows; `12px` (`md`) for KPI cards and content panels; `16px` (`lg`) for modals and LGPD highlight cards; and `full` (`9999px`) for status badges, role pills, and patient avatars.

```yaml
rounded:
  sm: 4px
  DEFAULT: 8px
  md: 12px
  lg: 16px
  xl: 24px
  full: 9999px
```

## Motion & Micro-interaction

Motion is crisp and functional. Button and tab state transitions resolve in `120ms` (`ease-out`) so clinical workflows feel immediate. Modals and drawers enter smoothly in `220ms` using deceleration easing (`cubic-bezier(0.2, 0, 0, 1)`). Nothing loops or animates purely for decoration, and `prefers-reduced-motion` is respected.

```yaml
motion:
  state-change:
    duration: 120ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 220ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Language & Tone:** Brazilian Portuguese (`pt-BR`), clear, clinical, and reassuring. Avoids jargon or marketing fluff.
- **Capitalisation:** Title Case for navigation items and page headers (*Agenda Inteligente*, *Painel Financeiro*); Sentence case for form labels, alerts, and clinical notes.
- **Action Labels:** Explicit verb-object labels (*Novo Agendamento*, *Finalizar Atendimento & Liberar Faturamento*, *Exportar CSV / Excel*).
- **Formatting:** Brazilian currency (`R$ 3.400,00`), 24-hour timestamps (`08:30`, `14:00`), `DD/MM/YYYY` dates, and masked `CPF` (`123.456.789-00`).

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Input Field** → `@components/input-field.html` — `input-field-text`, `input-field-icon`
- **Table** → `@components/table.html` — `table-standard`, `table-interactive`, `table-selectable`
