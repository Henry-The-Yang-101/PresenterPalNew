// Content scripts are classic scripts, so load the dialog as an ES module.
import(chrome.runtime.getURL("scripts/dialog.js"))
  .then(({ openPresenterPalDialog }) => {
    const anchorId = "docs-revisions-appbarbutton";
    const buttonId = "presenter-pal-toolbar-button";
    const logoUrl = chrome.runtime.getURL("assets/paired-screens.svg");
    let phoneConnected = false;
    let button;

    function updateIcon(element) {
      element.querySelector("img").src = phoneConnected ? logoUrl : logoUrl + "#disconnected";
      element.title = phoneConnected ? "Presenter Pal · Phone connected" : "Presenter Pal";
    }

    function watchPhone() {
      if (!chrome.runtime?.id) return;
      const port = chrome.runtime.connect({ name: "presenter-pal-toolbar" });
      port.onMessage.addListener(message => {
        if (message.type !== "phone.presence") return;
        phoneConnected = message.connected === true;
        if (button) updateIcon(button);
      });
      port.onDisconnect.addListener(() => {
        void chrome.runtime.lastError;
        phoneConnected = false;
        if (button) updateIcon(button);
        setTimeout(watchPhone, 1000);
      });
    }

    function createButton() {
      const element = document.createElement("button");
      element.id = buttonId;
      element.className = "presenter-pal-toolbar-button";
      element.type = "button";
      element.setAttribute("aria-label", "Open Presenter Pal");

      const icon = document.createElement("img");
      icon.alt = "";
      icon.width = 24;
      icon.height = 24;
      element.append(icon);
      updateIcon(element);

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
    watchPhone();
    // Slides may rebuild its header after navigation or a layout change.
    new MutationObserver(ensureButton).observe(document.body, {
      childList: true,
      subtree: true,
    });
  })
  .catch((error) => console.error("Presenter Pal could not start:", error));
