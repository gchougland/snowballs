# Combo frostfire texture

Final asset: `src/main/resources/Common/UI/Custom/Snowballs/ComboFireBlue.png`.

Created with the built-in `image_gen` tool in edit mode, using the existing
`Common/UI/Custom/Snowballs/ComboFire.png` as the edit target. The input was inspected
before generation. The original asset is preserved.

## Exact editing prompt

```text
Use case: precise-object-edit. Edit target: attached ComboFire.png, a game HUD animation sprite sheet. Recolor ONLY the visible grayscale/yellow flame pixels to icy cyan and blue flames: deep saturated electric blue outer flame, vibrant cyan body, pale ice-white highlights. Preserve exactly the original flame silhouettes, shape, placement, transparent holes, complete transparent background, and the 2-by-2 animation atlas: four equally sized cells, four centered flame frames, two columns and two rows, no gutters. This is a 64x64 PNG atlas containing four 32x32 pixel-art frames; please return exactly 64x64 if possible, otherwise maintain the exact grid and pixel art alignment for later reduction. Do not add any text, outlines, border, checkerboard, labels, icons, opaque background, shadows, or extra flames. Preserve the current four phase sequence. Transparent PNG with alpha is essential. Cool blue only, no yellow/orange/red.
```

## Output preparation and verification

- Generated output: `C:/Users/gchou/.codex/generated_images/01a0d99d-bde8-70f2-91ea-60bec91bf7dd/exec-d982e16d-8e0a-4f00-a747-323070707db2.png`.
- The generated PNG was 1254 by 1254 pixels with RGBA transparency.
- Reduced to 64 by 64 pixels using Windows `System.Drawing` with
  `Format32bppArgb`, `SourceCopy` compositing, `HighQualityBicubic` interpolation,
  and `HighQuality` pixel offset. No background was flattened into the image.
- The final PNG retains a two-column, two-row atlas of four 32 by 32 frames.
- Checked all 4096 pixels: 2545 have zero alpha; 1181 have alpha above 100 and
  a blue component exceeding red by more than 20. This confirms genuine
  transparency and substantial blue/cyan color in the visible artwork.
- Inspected the final 64 by 64 asset visually after resizing.
- Both sprites in `PlayHud.ui` use this asset with unchanged four-frame playback
  at 9 and 11 frames per second. No unverified Sprite tint property is required.

The client animation and appearance still require an in-game visual check.
