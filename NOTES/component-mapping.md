# How Seam Kit item data maps to real 1.21 components

**Storage on 1.20.1:**

- Custom components live at `tag["seamkit:components"]["<id>"]`, stored as the component's persistent codec output.
- When a world is upgraded to 1.20.5+, vanilla moves leftover item NBT into `minecraft:custom_data`, so the data arrives at `custom_data["seamkit:components"]["<id>"]`.
- A 1.21-side hook moves each known id into its real component.

**Vanilla components** (`VanillaComponents`) are views onto vanilla's own 1.20.1 NBT, which vanilla's 1.20.5 fixers already upgrade.

| Component id | Seam Kit storage on 1.20.1 | Real 1.21 component | Notes |
|---|---|---|---|
| (filled in per component as tasks land) | | | |
