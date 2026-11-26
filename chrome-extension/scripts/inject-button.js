// Content scripts are classic scripts, so load the dialog as an ES module.
import(chrome.runtime.getURL("scripts/dialog.js"))
  .then(({ openPresenterPalDialog }) => {
    const anchorId = "docs-revisions-appbarbutton";
    const buttonId = "presenter-pal-toolbar-button";
    let button;

    function createButton() {
      const element = document.createElement("button");
      element.id = buttonId;
      element.className = "presenter-pal-toolbar-button";
      element.type = "button";
      element.title = "Presenter Pal";
      element.setAttribute("aria-label", "Open Presenter Pal");

      const icon = document.createElement("img");
      icon.src = chrome.runtime.getURL("assets/paired-screens.svg");
      icon.alt = "";
      icon.width = 24;
      icon.height = 24;
      element.append(icon);

      element.addEventListener("click", (event) => {
        event.stopPropagation();
        openPresenterPalDialog(element);
      });
      return element;
    }

    function ensureButton() {
      // History sits inside a wrapper; insert beside that wrapper in the bar.
      const anchor = document.getElementById(anchorId)?.closest(".docs-titlebar-buttons > *");
      if (!anchor) {
        return;
      }

      if (button?.isConnected && button.nextElementSibling === anchor) {
        return;
      }

      document.getElementById(buttonId)?.remove();
      button = createButton();
      anchor.before(button);
    }

    ensureButton();
    // Slides may rebuild its header after navigation or a layout change.
    new MutationObserver(ensureButton).observe(document.body, {
      childList: true,
      subtree: true,
    });
  })
  .catch((error) => console.error("Presenter Pal could not start:", error));
