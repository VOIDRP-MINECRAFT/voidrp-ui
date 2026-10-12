# Third-party material

## Inter

The [Inter](https://rsms.me/inter/) typeface by Rasmus Andersson, under the SIL Open Font
License 1.1. `Inter-Regular.ttf`, `Inter-SemiBold.ttf`, `Inter-Bold.ttf`, `Inter-ExtraBold.ttf`
and `Inter-Black.ttf` (release 4.1) live in the plugin's resources and are baked into the
resource pack as bitmap sheets; the licence text travels with them — `font/Inter-OFL.txt`
inside the jar.

## Silkscreen

The [Silkscreen](https://github.com/googlefonts/silkscreen) pixel typeface by Jason Kottke,
under the SIL Open Font License 1.1: `font/Silkscreen-Regular.ttf`, licence in
`font/Silkscreen-OFL.txt`. Baked into the pack the same way, for counts and numbers.

## JetBrains Mono

[JetBrains Mono](https://github.com/JetBrains/JetBrainsMono) by JetBrains, under the SIL Open
Font License 1.1: `font/JetBrainsMono-SemiBold.ttf`, licence in `font/JetBrainsMono-OFL.txt`.
Baked into the pack for commands and typed text.

## Minecraft textures

**Not** in the pack. Item icons and the letters of the standard font are declared as
references to textures the client already has (`minecraft:item/diamond.png` and the like),
and the client draws them from its own files. All that ships with the plugin are the
measured widths: numbers, not images.
