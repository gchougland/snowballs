# Secret snowflake particle texture

The dedicated sprite is `src/main/resources/Common/Particles/Textures/Snowballs/Secret_Snowflake.png`.
It is exactly 32 x 32 pixels, RGBA PNG, with a genuinely transparent background.
Its opaque crystal spans 26 x 28 pixels. Both rotating cross particles use frame 0 at scale 1.05,
preserving the nearly full-block silhouette. Orbiting and collection flakes share the sprite
at scale 0.12-0.20. Linear blending preserves the crystal silhouette without an additive glow.

Created with the built-in image generation tool on 2026-09-25, then resized to 32 x 32 with
System.Drawing high-quality bicubic interpolation and SourceCopy alpha compositing.
No background was painted into the texture and no color-key extraction was used.
Validation found 540 fully transparent pixels and 342 pixels above half opacity.

Generation prompt:

```text
Use case: stylized-concept
Asset type: a single game-particle sprite for Hytale, a collectible icy snowflake, on genuine alpha transparency.
Primary request: Create a beautifully readable symmetrical six-arm snowflake particle sprite designed for downsampling to exactly 32 by 32 pixels. One centered snowflake only.
Style/medium: crisp pixel-art game sprite. Bold elegant hexagonal sixfold snow-crystal silhouette, six tapered arms with two short diagonal crystalline branches each, small open hexagonal center. Chunky enough details to stay readable at 32px. Delicate but strong geometry. Uniform substantial arm thickness.
Composition/framing: square image, frontal flat orthographic snowflake facing camera. Snowflake spans about 88 percent of canvas width and height with clear transparent padding; perfectly centered. Top and bottom arm point vertically.
Color palette: icy white main crystal, very pale cyan facet shading and bright white highlights, restrained medium ice-blue outline. Hard crisp boundaries.
Background: genuinely transparent alpha around the crystal and between branches, no baked checkerboard.
Constraints: transparent background, no glow, no bloom, no orb, no halo, no soft cloud, no sparkles outside the snowflake, no text, no border, no shadow, no perspective, no more than one snowflake. Sprite must retain a six-armed branching silhouette when reduced to 32x32. Export PNG with alpha.
```
