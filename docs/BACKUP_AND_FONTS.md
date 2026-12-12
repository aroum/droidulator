# Backups and custom fonts

Open **Settings → Backup and Restore** to export or restore a Droidulator ZIP backup.

A backup includes variables, constants, formulas, functions, scripts, numbered results,
REPL command and display history, the current REPL input, plot data and limits,
angle and display modes, preferences, all imported themes and fonts, and the active theme and font.
Restoring replaces calculator data and settings. Imported fonts are merged with the
existing collection; the active font from the backup is selected. Restoring does not
execute scripts or replay commands from history.

Archives are validated before installation. Keep a separate backup before replacing
data. This format is specific to Droidulator and is not an irbit backup format.

## Themes

Use **Load JSON Themes** to import ANSI palettes and **Theme palette** to switch
between them by name. The separate theme mode selector chooses Auto, Dark or Light.
**Delete Selected Theme** removes the active imported theme and selects built-in Gruvbox.
Backups restore the entire saved theme collection and selection.

## Fonts

Use **Load Fonts** to import one or more TTF/OTF files, then choose a font in the
**Font** selector. Nerd Fonts are supported as font files, including their private-use
glyphs; a glyph must be included in the selected font to render as intended. Interface
icons use vector drawables independently of the text font.

The library supports up to 32 distinct fonts, 16 MiB per file and 256 MiB total.
Identical files are deduplicated. Select **Default monospace** in the font list to keep
all imports, or use **Delete Selected Font** to remove the active imported font. Monospaced fonts
are recommended for code and aligned numerical output.

Font files are copied into app storage, so the original document does not need to
remain accessible. Exported backups contain the files and the selected font.
