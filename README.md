# Nova Local — Video (app/UI fork)

[![Latest release](https://img.shields.io/github/v/release/ashishexee/aos-Video?label=Latest%20release&color=blue)](https://github.com/ashishexee/aos-Video/releases/latest)

**Nova Local** is a local-only fork of [NOVA Video Player](https://github.com/nova-video-player/aos-Video),
made with ❤️ by [ashishexee](https://github.com/ashishexee). This repo is the
player front-end and main UI. Entry point (manifest) fork:
[ashishexee/aos-AVP](https://github.com/ashishexee/aos-AVP) — start there for the
full story, build instructions, and links to the MediaLib/FileCoreLibrary forks.
**Branch `local-only` is the default/main branch of this fork.**

Package: `org.courville.nova.local` (label “Nova Local”) — installs side-by-side
with stock NOVA (`org.courville.nova`).

## What’s different from stock NOVA

| Area | Stock | Nova Local |
|---|---|---|
| App open | Manual rescan required for new local files | **Auto-rescan on open** with bottom “Auto rescan started” banner; volume scan + import + scrape |
| Drawer “Rescan storage” | Import kick only, silently debounced, no feedback | **Same force-rescan as Settings** (volume scan + import + retry scrape), row pulse animation + toast, manual taps never swallowed |
| Messy filenames | Stuck in Non-scraped if regex/TMDB fails | **AI fallback** (OpenAI-compatible, Settings → AI integration): full metadata context, max 2 tries/file, plus **“Get info by AI”** button in the Get Info dialog |
| External playback | Android resolver every tap (re-asks per mime type) after slow pre-launch work | **REX Player (`xyz.mpv.rex`) only**, launched directly and instantly for local files; built-in Nova player fallback when REX absent |
| Sidebar | Shared folders / media servers / shortcuts / cloud / Help / Sponsor | Local-only: those entries hidden/removed (`nova_local_only` flag; code retained underneath) |
| Credits | Upstream store/FAQ/sponsor links | “Made with ❤️ by ashishexee” on the version row (taps to GitHub) and in About; upstream license files retained per Apache-2.0 |

## Install

Download the APK from [Releases](https://github.com/ashishexee/aos-Video/releases/latest)
and install it next to stock NOVA. For external playback, install
[REX Player](https://github.com/mpvRex/REX-Player) (stable) and enable
Settings → Video → “Use external player”.

## Build

Via the entry-point fork (recommended — fetches all modules at `local-only`):

```bash
mkdir aos && cd aos
repo init -u https://github.com/ashishexee/aos-AVP -b local-only
repo sync -j4
cd Video && ./gradlew -Puniversal assembleNoamazonDebug
```

See the [aos-AVP README](https://github.com/ashishexee/aos-AVP/blob/local-only/README.md)
for platform notes (SDK 37, Windows `-PskipNdkBuild`).

## Credits & license

Fork work by [ashishexee](https://github.com/ashishexee). Upstream NOVA / Archos
Video Player Community Edition contributors — Apache-2.0 (retained).
REX Player by the mpvRex project. Metadata by TMDB.
