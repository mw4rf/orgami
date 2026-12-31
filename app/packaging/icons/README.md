# The icon of orgami

| File | Used by |
|---|---|
| `orgami.icns` | the application of macOS, in the Finder and in the Dock; also the Dock during `./og run` |
| `orgami.ico` | the launcher and the installer of Windows |
| `orgami.png` | the application and the packages of Linux, 256 pixels |
| `source/orgami-mac.svg` | drawing of `orgami.icns`, with the margin that macOS wants |
| `source/orgami-app.svg` | drawing of the other two and of the images below |
| `source/orgami-bird.svg`, `source/orgami-bird-inverse.svg` | the bird alone, for a light and for a dark ground; not used yet |

The windows and the tray of Windows and Linux read
`app/src/main/resources/orgami/app/platform/icon/orgami-<pixels>.png`. These are the images of
`orgami.ico`, byte for byte, and `orgami.png` is the largest of them: `AppIconTest` fails if one is
changed without the others. The small ones have thicker lines, so they are not to be made by
shrinking a large one.
