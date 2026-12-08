# UI update: Collection and adaptive episode lines

## Product language

The shared navigation destination is presented as **收藏**. User-facing shelf actions and empty states use **加入收藏** and **我的收藏**. The internal repository/domain names (`LibraryRepository`, `LibraryEntry`) remain unchanged to avoid a needless persistence/API migration.

## Adaptive catalog rows

The work detail screen uses lazy row-based grids. Column count is derived from available width after subtracting the 14 dp horizontal list insets and 8 dp inter-cell gaps, with a target minimum cell width of 88 dp and a 1–6 column bound. Chapters share this compact layout. Anime episodes are displayed under their owning line instead of being flattened into one list.

## Episode line domain

`EpisodeLine` is a semantic type alias for the existing serialized `Season` record, preserving its serializer identity and the `seasons` JSON field. `Episode` exposes `lineId` as an alias of its legacy `seasonId` property. The optional `providerKey` retains the upstream grouping key where available.

AGE playlist names that are opaque machine tokens are retained as `providerKey` and shown with a readable numbered line label. OmoFun uses the public playlist heading and falls back to a numbered line. Yinghua retains its line number as the line title. Identical episode labels across different lines are intentionally not deduplicated.

## Validation

Provider parser tests assert that repeated episode labels remain attached to separate line IDs. Shared tests and Android/Desktop build validation are run by the update workflow before the changes are committed.
