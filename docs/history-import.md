# Android route imports and GPS history deletion

## Import files
Stop recording; open Data & privacy → Import GPX, KML/KMZ or CSV. Choose the format and file. Review UTC start/end, number of new points and exact duplicates. Cancel leaves the database unchanged. Import only files you trust. Waylog reads the selected file locally and does not upload it.

- GPX 1.0/1.1 track segments with a timestamp for every track point. No inferred timing from waypoints or untimed route geometry.
- KML 2.2 timestamped Points and Google extension gx:Track with matching when/coord pairs. A KMZ may contain one KML document. No external links, untimed LineStrings or polygons; use a reference route instead.
- Waylog point CSV, or this exact minimal UTF-8 CSV header: `time_utc,latitude,longitude`. Use an ISO 8601 timestamp with UTC offset; no free-form coordinate strings or inferred dates. The Waylog point CSV includes per-point measurement and segment columns; mileage-only CSV is not a GPS source.

The selected raw file is limited to 16 MiB, 100,000 fixes, and XML depth 64. KMZ expansion is limited to 32 MiB and 64 entries. Files are read without ZIP extraction or network access; document type declarations, XML entities and traversal names are rejected. A route with no valid timed fixes is rejected. Original GPS coordinates are precise; stored fix times have millisecond resolution. Explicit segments remain disconnected. For formats without requested interval metadata, the recorded elapsed interval is capped at 300 seconds and gaps beyond it remain disconnected. Waylog's usual plausibility limits still apply.

Matching timestamp/latitude/longitude fixes skip across import sessions; confirmed duplicate rows remain intact. GPS history imported from these formats is recorded as local history. Existing export privacy zones still apply but are not a guarantee that a new import contains no private coordinates.

## Undo a batch
Data & privacy → Import history & undo. Each supported route-file batch lists the number originally added and the surviving rows exclusively owned by that batch. Review the count, then explicitly confirm undo. Existing or later-shared matching rows are preserved. Repeating the same parsed import inserts no new points and does not change earlier ownership. A distinct confirmed import sharing the same fix releases exclusive ownership; undo never claims that shared row again. This provenance belongs to this device and is not transferred in shared exports or recovery backups. Older JSON/Google imports use their existing merge routines and do not get batch undo.

## Selective deletion
Open Data & privacy → Delete selected dates, choose a start and end minute and preview. Or open a timeline trip and select Delete trip GPS points. A trip excludes endpoints shared with neighboring trips; the preview is scoped to the recording session. Confirm only after checking number of GPS points and dates. The database rejects stale previews instead of broadening deletion to new fixes. Local steps stored with the deleted fixes are removed; saved places, zones and already exported or backed-up files remain. Only trip label/note/photo and join/split entries anchored to an actually removed session/time with no remaining matching fix are cleaned up; unrelated labels are kept. Pending metadata cleanup is recorded with the database deletion and retried before a new import. Notes anchored to remaining history stay. The next full backup starts a new chain; prior files are not altered. Deleted points cannot be recovered from the current database, but may exist in previously saved files.

On iPhone, Settings → Delete selected dates and Explore → continuous trip → Delete trip GPS points also require a preview and explicit confirmation. The iPhone does not yet support GPX/KML/KMZ/CSV history merge or batch undo; the current JSON import is unchanged.

The test fixtures use synthetic points only. Tests cover v3 SQLite upgrade, exact deduplication, undo ownership, stale previews, date/session scopes, segment boundaries, export CSV round trip and malformed/unsafe files.
