# Komiho Changelog

## v2.0.0 (2026-12-29)

Synced upstream 2.0.0 features (all 1.9.x fork customizations are preserved):

- **Reworked MediaTek NPU image enhancement — thanks to GitHub@AngusHong for testing feedback; update to the [MTK model package](https://github.com/ruzhe85/Komiho/releases/download/qnn-model/komiho-model-mediatek.apk)**
- **New paged panel-by-panel reading: automatic panel detection for the classic Buka comic-style panel-by-panel experience**
- **New webtoon panel-by-panel reading: automatically turns webtoons into paged panels, greatly improving the reading experience**
- New: folders inside an archive can now be navigated
- Improved reader status line now shows image enhancement status and panel progress
- Improved 115 source now supports loose images, EPUB/PDF/MOBI, auto-continuing to the next volume and list covers, consistent with other sources
- Improved NPU enhancement now supports Snapdragon 8EE6/8E6 ([V85 model package](https://github.com/ruzhe85/Komiho/releases/download/qnn-model/komiho-model-v85.apk))
- **Windows real-time upscaling comic reader [NeeView+](https://github.com/ruzhe85/NeeView-Plus/releases) has been released**

### MTK device support

| Chip | Tested devices | Status |
| --- | --- | --- |
| Dimensity 7 series (7300 / 7500 etc.) | OnePlus Turbo7, HONOR X90 Pro Max | Available |
| Dimensity 8 series (8300 etc.) | HONOR Power2, OPPO Reno16 | Available |
| Dimensity 9 series (9000 / 9200 / 9300 / 9400) | Samsung Galaxy Tab S10 Ultra (9300+) | Available |
| Dimensity 9 new NPU (9500) | OPPO Find X9s Pro | Available |
| Dimensity 9 new NPU (9600 / 9600 Pro) | OPPO Find X10 Pro Max (9600 Pro) | Not supported yet |

> Notes:
> 1. Dimensity 9500 uses a new NPU architecture; availability depends on vendor firmware
> 2. Dimensity 9600 / 9600 Pro official tooling is incomplete and is blocked by default
> 3. MTK models compile on first use; some models may not work on some devices
> 4. The phone system must ship the matching NPU driver
> 5. On some devices it may fail due to system firmware and fall back to GPU mode automatically

## v1.9.24 (2026-12-26)

- Added long-press actions on folders and books in the shelf tree: "Rename" and "Delete original folder / file" (works for Local, WebDAV and SMB sources; 115 is not supported yet). Deletion asks for confirmation, lists the affected items, and folders are removed recursively together with all their contents, irreversibly
- Added multi-select in the shelf tree now covers folders as well as books, and the selection bar gained "Delete original files" (the old "Select all books in this folder" became "Select all in this level", selecting folders too)
- Fixed sorting by file name: choosing "File name" in the shelf tree kept the previous descending direction, which put `0001[0].jpg` before `0001.jpg`; "File name" now defaults to ascending (A→Z) and natural ordering in the file browser handles punctuation without platform collator quirks, so `0001.jpg` consistently sorts before `0001[0].jpg`; the older shelf's "File name" sort now uses natural ordering as well

## v1.9.23 (2026-12-26)

- Fixed WebDAV comic RAR/CBR archives not loading covers: RAR cannot be random-accessed, so cover generation previously hit the forced whole-file fallback (with no fallback directory on the cover path) and gave up. Covers are now extracted by streaming the download and decompressing sequentially until the first image, stopping right there with no full download needed
- Fixed newly added local folder sources on the shelf "All sources" page not showing recent reading / read stats: local history was always attributed to the built-in "Local storage" source. History is now attributed by path, so extra local folder sources stay in sync with the default local source (recent reading, folder cover mosaics, read counts)
- Added the default "Local storage" source card can now be removed via long-press → "Remove default local source" (removes the entry only, files and history are kept); restore it from the "+" menu or the empty-state "Restore default local source" button
- Improved shelf folder grid view: page count now shows as a badge on the cover after reading, while the card subtitle keeps showing the file size instead of being replaced by the page count

## v1.9.22 (2026-12-25)

- Reverted the descreen feature per request: removed the custom AI "Descreen (keep line art)" added in 1.9.18 along with its 1.9.19–1.9.21 follow-ups, and restored upstream's "Reduce moiré" (AI area downscale + filter strength). The settings entry, defaults and native implementation now match upstream, and the blurring issue from the previously enabled toggle is gone

## v1.9.21 (2026-12-25)

- Fixed AI "Descreen (keep line art)" doing nothing on large images (1.9.20 regression): the 1.9.20 memory guard skipped any enhanced image above 8 megapixels, while AI 2x output is typically 9–12 MP for regular pages and 20–32 MP for webtoon strips, so the filter was effectively skipped page-wide with no visible change. It now runs in memory-bounded stripes, keeping the same peak memory while applying to images of any size (including very tall webtoon strips)

## v1.9.20 (2026-12-25)

- Fixed AI "Descreen (keep line art)" blurring the whole page while halftone dots remained: rewrote it as structure classification — line art, text and solid blacks are detected and copied pixel-for-pixel (no soft blending, no blurring), and only genuine halftone regions are replaced with flat gray; white paper, flat fills and gradients are left completely untouched; tone is re-estimated with ink excluded and extrapolated around lines to remove gray halos and leftover dots beside strokes

## v1.9.19 (2026-12-25)

- Fixed all WebDAV source covers starting to load in the background at app launch, before entering any WebDAV source: the source cards page now only reads existing cached covers and never starts generation; entering a source loads that source's folder and book covers, entering a subfolder loads that folder's covers, and deeper levels work the same way; pending cover jobs are discarded when leaving a folder
- Fixed AI "Descreen (keep line art)" having almost no visible effect: rewrote the descreen algorithm with an image-width-adaptive larger radius to integrate screentone into flat gray, and a wide-background-difference line art/text protection mask; it now flattens dots with a 6–12 px period after 2x upscaling while keeping line art and text sharp

## v1.9.18 (2026-12-25)

- Fixed the tap zone hint flashing every time the reader opens: it now only appears when "Show tap zones when starting to read" is enabled in settings
- Fixed missing WebDAV / SMB folder and book covers: remote covers in the shelf tree are generated on demand again (refreshing automatically when ready), and WebDAV folders now show their own folder cover
- Fixed "Add to shelf" from local files having no effect: it now adds the folder as a local-path source and refreshes the shelf immediately; the local path editor gained a system folder picker button
- Added AI "Descreen (keep line art)": integrates source screentone into flat gray and preserves line art and text with a gradient mask, with Light / Medium / Strong levels (default Medium); replaces the old "Reduce moiré" whole-image blur
- Updated the app icon (comic speech bubble K over an open book) plus a monochrome layer for Android 13 themed icons

## v1.9.17 (2026-12-24)

- Fixed accidental tap detection in webtoon mode: the immediate-tap check now uses the RecyclerView touchSlop and tracks the maximum movement over the whole gesture; once the gesture scrolls or uses multiple pointers, releasing never dispatches a tap — fixing the menu popping up while swiping with tap zones set to Disabled and the page jump when tap zones are set to Left/Right
- Fixed tap-to-turn and manual scrolling fighting each other: starting a finger drag immediately cancels the tap-scroll animation, and tap-to-turn stops any leftover fling before starting
- Added customizable tap zone actions: for each tap zone layout (Default / L shaped / Kindlish / Edge / Right and left / Disabled), every region can be assigned its own action — Menu, Previous page, Next page, Left, Right, Previous chapter, Next chapter or None; paged and webtoon modes keep separate settings
- Added a visual zone preview and editor in Settings → Reader and in the in-reader Reading mode page (select regions, reset to defaults); behavior is unchanged until customized, and tapping still toggles the menu in Disabled mode by default

## v1.9.16 (2026-12-24)

- Fixed folder card subtitles to show how many subfolders it contains (or how many books when there are no subfolders, counted from visited-directory cache only), instead of showing the reading page of a book inside; individual books still show "current page/total pages"
- Fixed scroll position restoration when entering a subfolder from a folder/book list and returning with the back gesture or back key (grid and list positions are remembered separately, and the shelf home position is kept too)
- Added support for adding arbitrary local paths to "All Sources" (the + button at the top-right or long-press Local Storage); a local path opens as its own source and works with absolute paths outside the current browse root
- Added long-press management on source cards: edit or delete local paths; edit name, address and credentials or delete WebDAV / SMB / 115 sources without deleting files or reading history
- Improved source root cards and folder covers still rely only on history and visited-directory caches, with no prefetching

## v1.9.15 (2026-12-24)

- Added folder cover mosaics (up to 4 tiles): shows the most recently read books in the folder first, fills remaining tiles with sorted subfolder covers, and falls back to the first sorted book's cover for book-only folders without reading history
- Updated visited (cached) folders to keep showing their subfolder/book covers after returning instead of a bare folder icon; source root cards also show cover mosaics
- Updated folder cover mosaics to follow the active sort order (re-resolved from cache only, no network re-listing); covers and counts still rely only on history and visited-directory caches without prefetching

## v1.9.14 (2026-12-23)

- Refactored the shelf into "source root cards -> multi-level folder navigation": local / WebDAV / SMB / 115 each appear as a root card, and the shelf lists all books and subfolders in the source directory
- Added breadcrumbs and a back stack for folder levels (back gesture steps up one level), plus sorting by last read / added time / file name / reading progress in ascending or descending order, with persisted sort and view settings
- Added current-level search, empty/error states and manual refresh; folder covers and read/total counts only use history and already-visited directory caches (no prefetching; a rate-limited prefetch toggle is available in the menu)
- Added a "Resume Last" floating button at the bottom-right of the shelf home to reopen the last read book with one tap
- Kept the File Library (4th tab) in-place file browsing separate from the shelf tree

## v1.9.13 (2026-12-12)

- Improved shelf folder aggregate cards: badge now shows "read/total" (e.g. 2/8) instead of "N books"; total is counted per source (local/WebDAV/SMB/115, cached)
- Improved shelf folder aggregate cards: the line under the folder name now shows the current reading page of the cover book (the one last read) instead of "Folder"

## v1.9.12 (2026-12-11)

- Fixed WebDAV PDF covers no longer download the whole file: now only the first page's embedded image is fetched via HTTP Range; covers are skipped (never fully downloaded) for vector/encrypted PDFs
- Fixed back gesture at the top level of the File Library (4th tab) to return to the Shelf tab instead of exiting the app

## v1.9.11 (2026-12-11)

- Added cover loading quality levels (low/medium/high, inspired by MoreReader's size + JPEG quality), switchable in Settings > Advanced; newly generated covers apply the chosen level
- Added long-press menu on a shelf book to reload its cover (clears just that book's cache and regenerates, source files untouched) or enter multi-select

## v1.9.10 (2026-12-11)

- Fixed WebDAV covers inflating traffic/cache via full-file downloads; covers now read only the needed first image and are skipped (not fully downloaded) when the server lacks Range support or the file is rar/7z. In-reader prefetch/fallback is unchanged

## v1.9.9 (2026-12-10)

- Fixed the shelf empty-state text flashing on startup; it no longer shows before data loads
- Added auto-grouping of leaf folders with 2+ read books into one folder entry, cover from the latest read book

## v1.9.8 (2026-12-08)

- Fixed a one-frame flash of the file-library top bar on cold start; the first frame now lands on the final tab
- Fixed WebDAV single-file books showing only their parent folder name on the shelf; they now show the current page

## v1.9.7 (2026-12-06)

- Removed the redundant "shelf" card strip on top of the shelf tab; the filter row now sits directly above the shelf
- Fixed folder entries showing a fixed count of 4; they now show the real number of child items (4 was only the cover limit)
- Fixed switching source from the file-library tab's top-left picker jumping back to the shelf tab; it now stays in the file library

## v1.9.6 (2026-12-05)

- Fixed adding a folder from the file browser no longer prompts for a shelf name; it goes straight into the single default shelf
- Removed the "New shelf" button on top of the shelf tab (there is only one shelf by default)
- Fixed the oversized grey background behind covers; covers now fill the cell with no leftover grey border

## v1.9.5 (2026-12-05)

- Fixed grid column count 4 being impossible to select; replaced the float slider with discrete 1-8 buttons
- Fixed covers being squashed when grid rows/columns change; covers now keep their aspect ratio
- Fixed back navigation for folders opened from the shelf: returning at the entry folder now goes back to the shelf, while folders opened from the file browser still follow directory hierarchy
- Added cover collages for folder entries on the shelf (up to 4 child covers plus a folder badge), still referencing original files only
- Merged "All" and "My shelves" into one shelf page: shelf cards strip on top, all books below

## v1.9.4 (2026-12-05)

- Removed the "Shelf · all references to local files" hint line and its redundant plus button
- Moved book search into a toolbar magnifier icon next to the add button; the input row only appears when opened
- Added configurable grid columns and rows per screen (shelf overflow menu → Grid layout)
- Fixed blurry webtoon covers: crop the top of page one at native resolution in a 2:3 ratio; regular covers unchanged
- Improved multi-select layout into two rows; Back now exits multi-select instead of closing the app
- Added "Add to shelf (incl. subfolders)" to long-pressed folders in the file browser — path reference only
- Added folder entries to shelves, including nested folders; tapping one opens that directory
- Fixed total reading time so it survives file/record deletion; removed the redundant "kept deleted" stat

## v1.9.3 (2026-12-05)

- Redesigned shelf information architecture: four fixed top-level entries — Shelf / Continue / History / Files. "Continue" is no longer duplicated inside the shelf
- Redesigned shelf presentation: "All" is now a three-column cover wall with source badge and progress capsule; "My Shelves" uses shelf-card furniture with mini spines and a board
- Redesigned shelf detail: entering a shelf opens a dedicated page showing only its books. The back arrow, system back and swipe-back all return to My Shelves instead of jumping to the source dashboard
- Redesigned membership: pick books from the detail page and add them in one batch; long-press a cover to remove it from the shelf (source file untouched)
- Redesigned Continue: a large hero card for the most recent book, followed by the rest of the in-progress list
- Fixed returning from the reader landing on the Files tab when launched from Shelf or Continue; it now returns to the originating entry
- Fixed the cluttered stack of statistics banners and filter chips; stats are now a single compact line
- Kept no-update semantics, in-place reading with no file copies, and preserved gray history after deletion

## v1.9.2 (2026-12-05)

- Reworked Shelf: top navigation is now three sections — All / Continue / My Shelves
- Added real multi-shelf support backed by shelves / shelf_books tables; one book can belong to several shelves; create, rename and delete shelves. Deleting only drops references, never source files or reading history
- Added per-shelf privacy: password, hint, hidden flag and biometric-unlock preference
- Added shelf membership management: check books in / out, long-press to read directly
- Added detailed reading stats: duration, sessions and page turns per day and per book, with a 7-day overview on the shelf
- Kept no-update semantics, in-place reading with no file copies, and preserved gray history after deletion

## v1.9.1 (2026-12-05)

- Added unified Shelf: file-source navigation is now Shelf / Continue / History / Folders. Shelf supports search, source filter, grid/list, sorting by last read / added / name / progress, with source badge, progress and file size on each item
- Added Continue tab: only in-progress books, grouped by Today / Yesterday / Earlier, with one-tap resume from the last page
- Added shelf organization: Unfinished / Finished / Recently added / Folder collections, long-press multi-select to mark finished, assign a group or remove from shelf. Removing only drops the reference; source files and reading history are untouched
- Added a top-right "+" shortcut on Shelf that opens the original file browser (local / WebDAV / SMB / 115). Files are referenced in place and never copied into private app storage
- Added a shelf statistics banner showing total reading time, book count and missing-source count

## v1.9.0 (2026-12-02)

- Added 115 cloud drive source (direct OpenAPI): browse, search and sort files; chapters and reading progress are synced
- Added page number to the reader status bar plus adjustable item order: page/battery/clock can be toggled and shown in one line, with selection order as display order. The existing top/bottom, per-item left/center/right position, font size and opacity settings are preserved
- Optimized remote large-file handling (WebDAV / 115): a confirmation prompt appears before caching files above a threshold; declining suppresses the prompt for 60 seconds, and the threshold is configurable under Settings - Storage
- Optimized pager fit-screen zoom: auto-zoom now targets spread scans only (aspect ratio tightened to 1.4~1.55), so single-page 16:9 landscape images are no longer magnified by mistake
- Fixed CPU enhancement tiers being wrongly marked as skipped: CPU resampling and E-Ink-converted CPU tiers now record timing and show the status badge correctly
- Synced upstream 1.9.0 progress push while screen-off and remote progress following

## v1.8.8 (2026-11-29)

- Added reader status bar: shows the current time and battery level, at the top or bottom of the screen. Time and battery each have their own left/center/right position, with adjustable font size and opacity (off by default; enable under Reader settings → General → Status bar)

## v1.8.7 (2026-11-27)

- Fixed bookshelf cover flashing when resuming from Recent/History: the reader now opens first, and the folder navigation is applied only after the reader closes

## v1.8.6 (2026-11-27)

- Improved ZIP/CBZ first page: unencrypted entries in the central-directory reader are now streamed in chunks instead of copying the whole compressed entry into memory first, reducing the pre-decode memory peak
- Fixed Recent and History being linked: deleting a local book now removes it from Recent automatically, while History keeps the greyed-out record for manual deletion

## v1.8.5 (2026-11-27)

- Fixed longer black screen when opening ZIP/CBZ books: removed the global cover memory-cache clear that ran 2 seconds after entering the reader and collided with first-page decoding/GC
- Improved Kept the three-tier thumbnail cache and concurrency gate without forcing library covers to be decoded again

## v1.8.4 (2026-11-27)

- Removed the PDF crop-margin setting; PDF pages now use the reader's standard border cropping again
- Fixed the ~1s black screen and slower loading caused by the previous version forcing full PDFium re-rendering of every page

## v1.8.3 (2026-11-27)

- Improved Rebuilt the reader progress-bar thumbnail pipeline: three-tier cache (memory / disk / on-demand) plus a 3-way concurrency gate and heap-budget admission, fixing out-of-memory crashes while scrubbing SMB / WebDAV books
- Improved Thumbnails now use zero-copy byte decoding; SMB/WebDAV/archive pages fetch the source once and repeated scrubbing is instant
- Improved While the seek bar is held down only placeholders are drawn and images load on release; library cover cache is released on demand when the reader is memory-constrained

## v1.8.2 (2026-11-27)

- Fixed PDF crop margin not taking effect: gap is no longer removed by the general "crop borders" feature when margin is enabled
- Improved PDF margin color now contrasts with the reading theme (light gray on white themes, white on dark themes) so the gap is always visible


## v1.8.1 (2026-11-27)

- New History tab stats card: total reading time, book count, and deleted-but-kept count
- New Each history entry now shows that book's cumulative reading time
- Improved Deleting a local file now keeps its reading record (time and progress) by default; deleted-file entries are greyed out and can be removed manually from History


## v1.8.0 (2026-11-27)

- New Settings → About: "Check for updates on startup" toggle, off by default; manual check remains available
- New PDF crop margin setting (−/+ 1% steps, 0–20%, PDF only)
- New Folder shortcuts on the Recent tab (local/WebDAV folders, three-dot menu to remove)
- Improved Local ZIP/CBZ/EPUB now open via the central directory index for much faster opening and page jumps (synced from upstream 1.8.0)
- Improved Local file browser no longer jumps back to the first row after deleting, creating, renaming or moving files
- Improved Long-press a file now shows name, size, modified time and path (multi-select remains in the dialog)
- Fixed Extra blue outline around folder covers
- Fixed PDF crop margin not taking effect when enabled (applied on dual-page/byte path, redraw immediately)

## v1.7.0 (2026-11-07)

- New Local file browser now supports long-press file management
- New File browser (local / SMB / WebDAV) now shows reading progress
- New File browser (local / SMB / WebDAV) adds a compact grid display mode
- New Image enhancement — NPU power mode: Performance is faster but runs hotter, Balanced runs cooler at moderate speed — pick whichever suits you
- New Settings → Komga: choose whether to show the file name or the title
- New Settings → Storage: cache size limit
- **Improved The PDF reading module was rewritten, fixing slow opening, stuttery reading and blurry output**
- Fixed Opening EPUB files could crash back to the file browser on certain Android versions

## v1.6.0 (2026-10-28)

- New Paged-mode page animation: choose between Slide / Cover / Page-curl
- New Paged-mode double-tap zoom toggle; turning it off removes the double-tap delay so taps respond immediately, zoom with a two-finger pinch instead
- New (experimental) Image enhancement — MediaTek NPU upscaling ([MTK model package](https://github.com/ruzhe85/Komiho/releases/download/qnn-model/komiho-model-mediatek.apk))
- Improved E-Ink skin is now a solid-color design
- Improved Double-page split logic
- Fixed Komga reading progress occasionally resetting when a book was opened from the chapter list
- Fixed AVIF covers not showing on some OEM ROMs missing the underlying codec
- Fixed image enhancement being dropped when turning pages quickly in paged mode
- Fixed SMB browsing starting directory being duplicated when opened from history

### MediaTek NPU upscaling — notes
- The developer has no MediaTek device; this feature is experimental
- The model is compiled on first use; after that it is reused and there is no further wait
- The official support list is too vague: in theory any SoC from MT6878 onward works, but whether compilation actually succeeds depends on the NeuroPilot and NPU driver shipped in the vendor firmware
- On failure it falls back to Vulkan; the badge shows GPU

## v1.5.0 (2026-10-14)

- New E-Ink mode (Settings → Appearance): the reader switches to a dedicated E-Ink grayscale mode. Tested on a limited set of devices — feedback and suggestions are welcome
- New MOBI/AZW3/AZW support
- New Reading background "Parchment / Kraft"
- New Deep crop: crops by the connected-component content bounding box, cutting through black frames, watermarks and page numbers
- New Settings → About → Feedback & suggestions (GitHub issue / Tencent Survey)
- Improved WebDAV covers now also work for folders (WebDAV → show covers)
- Improved Super-resolution scheduling: a page preempted by rapid taps in paged mode is re-run after the paging pause
- Fixed Double-page pairing got out of sync after rotating the screen
- Fixed Bottom navigation icons were squeezed by the system navigation bar
- Fixed Missing simplified/traditional Chinese translations in the reader menu and some settings

## v1.4.1 (2026-10-04)

- Fixed Reading history could not record the page number
- New WebDAV sync
- New Image enhancement — moiré reduction
- New Settings → Advanced → progress bar thumbnails
- New Settings → Advanced → export diagnostic log
- New Settings → Advanced → show WebDAV covers
- New NPU models Real-CUGAN Pro/SE (requires updating the model package)
- Improved AI enhancement scheduling, Vulkan inference, and progress bar dragging performance
- Improved Auto webtoon mode detection
- Fixed PDF cover / page count display
- Fixed DRM-protected EPUBs now clearly report that they can't be read
- Fixed Permission-only encrypted PDFs no longer ask for a password
- Fixed Certificate-based DRM PDFs now show a clear message instead of looping on "wrong password"

## v1.3.1 (2026-09-26)

- New Image enhancement — "Force AI on large images" toggle: images with enough resolution but poor scan quality also get AI detail restoration
- New Remote cache progress animation
- Improved Enhancement badge now shows the output resolution
- Improved "Opening" hint shown while decoding to avoid a black screen with no feedback
- Fixed WebToon mode could intermittently get stuck on the loading spinner
- Fixed Image-type EPUB falls back to the file browser after opening
- Fixed Settings → Storage "remote cache" stats missed the PDF cache

## v1.3.0 (2026-09-25)

- New Local / WebDAV / SMB PDF reading
- New File browser search
- New Image enhancement — denoise
- Improved File browser now sorts by number / letter / pinyin initial
- Fixed Nubia / Red Magic failing to load NPU models

## v1.2.0 (2026-09-19)

- New AI image upscaling (GPU / NPU): base code ported from [mihon_img_upscale](https://github.com/HaoweiLi97/mihon_img_upscale)
- New Source management gains a "Startup" section to pick the default cold-start behavior
- New Same-path folder auto-load; loose-image folder continues to the next volume after finishing one
- Improved Reader performance improved, several bugs fixed
- Improved Reader paged and WebToon mode cache values are now adjustable
- Improved Image enhancement applies in real time
- Improved Komga UI reworked — downloads now work
- Improved Enhancement badge shows engine and timing accurately per page
- Fixed Full i18n (zh / zh-TW / en); all screens display correctly after switching language
- Fixed Cold start always landed on the welcome page
- Fixed SMB / CIFS browsing could intermittently fail when the OS reclaimed the idle connection
- Fixed Komga recents cover used the series cover instead of the book cover

## v1.1.0 (Komiho) (2026-09-12)

- New Local file browsing
- New WebDAV share browsing
- New SMB/CIFS share browsing
- New Local bookmarks and history
- New Source management — one place to manage every source
- New Recents, now the default start page
- Improved Komga UI redone — much nicer to use now
- Improved Manga reader performance improvements

## v1.0.6 (Komiho)

The first publicly released Komiho version, with the following capabilities:

### Server Connections
- Connect to a self-hosted Komga server via URL + API-Key (`X-API-Key`), validated before saving.
- **Multiple Komga servers**: add several servers and switch the active one in settings; each can be edited / deleted (with confirmation).
- An old single-connection config is auto-migrated to a single entry on first launch.
- Fix: the "reconfigure connection" button wrongly jumped back to the home screen; "clear connection" now clears only connection data instead of wiping display / theme / language preferences.

### Library Browsing
- Library / Series / Book three-tier model, aligned with Komga (Series = book, Book = chapter).
- Library list, series grid (covers from Komga thumbnails), series detail (books in order).
- Home aggregation of Keep Reading / On Deck, semantically aligned with the Komga Web Dashboard.
- Top-bar library selector (DropdownMenu) to switch the current library quickly.

### Reader
- Reuses the full MihonSY reader: paged (LTR / RTL / vertical), webtoon, double-tap pinch zoom, double-page, reading settings, progress memory.
- Progress write-back: marks `completed` at the last page; book-level + series-level (`/api/v2/series/{id}/read-progress/tachiyomi`) progress is throttled back.
- Fix: the reader / detail page no longer wrongly shows "Open in WebView" / "Open in browser" / "Share" (Komga uses an internal scheme with no real web page, hidden for Komga); the reader bottom-button settings also hide these three.

### Image Enhancement
- Lanczos3 (1.5x / 2x / 2.5x / 3x), lightweight with no heavy models.

### Search & Filter
- Global keyword search.
- Filter by tag / author: on the home search the scope is all libraries, inside a library it is the current library; switching tabs reloads automatically.
- Search results reuse the library display mode (no longer a fixed flat 1×3 layout).

### Settings & About
- Appearance, Reader, Server connections (multi-server manager).
- **About** page: show version, check for updates, and a GitHub source link (update checker targets `ruzhe85/Komiho`).
