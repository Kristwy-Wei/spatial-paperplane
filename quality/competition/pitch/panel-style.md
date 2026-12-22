# Unified flight panels

The same MainStage HUD Attachment owns all ten Preview states. Main instruments stay transparent; help and room preparation replace its content, and More expands inline. Existing head anchor, flight controls, room calibration gate and player progress remain unchanged.

Preview: [hud-preview.html](hud-preview.html). Generated index: [hud-preview.regions.json](hud-preview.regions.json). Main native owner: `app/src/main/java/com/example/spatialpaperplane/ui/MainStage.kt`; shared styling: `ui/FlightPanelStyle.kt`.

Shared colors: ink#E8F2EC, mint#B4F6DF, dim#9DBCB1, champagne#EDCF91, content surface#111B22 at86percent alpha, action fill#293A40 and accent foreground#172A25. All content states use324dp outer width and12dp padding. Backed content has12dp corners; native Small Buttons have8dp corners. Main instrument labels and numerals use monospace; guidance uses18sp semibold headings and14sp body text. Selected aircraft use mint fill/dark text, primary completion actions champagne/dark text; SDK controls retain disabled and interaction handling.

Preview interactions are simulated: More expands/collapses in each instrument; five selectors update their selected appearance; help/back navigate the Preview examples. Real native callbacks still select aircraft, close help, respawn, or open system calibration. Browser background/scrolling do not represent additional app windows, physical size or system calibration data. Room states are samples; no real scan or player preferences are changed for preview.

Independent authored2D design review: PASS after correcting reward/completion colors, completed-ring guidance and the trailing collapse action. All ten states and six individual views were inspected; browser toggles/selection/disabled checks passed. Native contrast/occlusion and physical input remain separate. See [review record](panel-style-review.json).
