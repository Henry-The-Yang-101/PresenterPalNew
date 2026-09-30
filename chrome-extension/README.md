# Presenter Pal Chrome extension

Load this directory as an unpacked extension at `chrome://extensions` (enable
Developer mode, then choose **Load unpacked**). Refresh an open Google Slides
presentation after loading or reloading the extension.

The manifest runs `scripts/inject-button.js` only on
`https://docs.google.com/presentation/*`. That script places the toolbar button
immediately before Slides' slideshow control and imports `scripts/dialog.js` for
the modal dialog. Their styles are kept in `styles/`. The extension currently
requests no additional permissions.
