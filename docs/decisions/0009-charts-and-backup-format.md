# 0009: Charts are drawn on Compose Canvas; the backup file is hand-mapped JSON

Date: 2026-11-28

## Context

The PRD recommends Vico for charts "or Compose Canvas if Vico does not fit", and asks for a versioned JSON export of every piece of app data (4.9).

## Decision

- **Charts: Compose Canvas, no chart library.** The app needs three simple shapes: a 12-bar chart, a line chart with tappable points, and a small trend line in a list row. Drawing them directly keeps full control over tap targets and font scaling and adds no dependency to keep in step with Compose.
- **Backup: one JSON file, built and read by hand with `kotlinx.serialization.json`** (the tree API, no compiler plugin). The file holds `format` ("setlist-backup"), `version` (starts at 1), `exportedAt`, the database schema version, and one array per table with every column, ids included.
- **Import is all-or-nothing.** The whole file is parsed and checked first (format name, version not newer than this app understands, required fields, every reference pointing at a row in the file). Only then are all tables replaced inside one transaction. A file that fails any check changes nothing.
- A newer backup `version` is refused. An older one is upgraded in memory before it is checked.

## Alternatives rejected

- **Vico.** Capable, but its API changes between major versions and most of it would go unused.
- **Generated serializers (the serialization compiler plugin).** Less code, but the file format would follow the Kotlin classes by accident. Mapping by hand makes every field of the format an explicit decision.
- **Exporting the SQLite file itself.** Not readable, and tied to the schema version.
