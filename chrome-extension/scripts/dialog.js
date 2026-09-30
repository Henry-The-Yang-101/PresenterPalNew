let activeDialog;

export function openPresenterPalDialog(trigger) {
  if (activeDialog?.isConnected) {
    activeDialog.querySelector("button")?.focus();
    return;
  }

  const previousFocus = document.activeElement;
  const dialog = document.createElement("dialog");
  dialog.id = "presenter-pal-dialog";
  dialog.setAttribute("aria-labelledby", "presenter-pal-dialog-title");
  dialog.setAttribute("closedby", "closerequest");

  const header = document.createElement("div");
  header.className = "presenter-pal-dialog-header";

  const title = document.createElement("h2");
  title.id = "presenter-pal-dialog-title";
  title.textContent = "Presenter Pal";

  const closeButton = document.createElement("button");
  closeButton.className = "presenter-pal-dialog-close";
  closeButton.type = "button";
  closeButton.title = "Close";
  closeButton.setAttribute("aria-label", "Close Presenter Pal");

  const icon = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  icon.setAttribute("viewBox", "0 0 24 24");
  icon.setAttribute("width", "24");
  icon.setAttribute("height", "24");
  icon.setAttribute("fill", "none");
  icon.setAttribute("stroke", "currentColor");
  icon.setAttribute("stroke-width", "2");
  icon.setAttribute("stroke-linecap", "round");
  icon.setAttribute("aria-hidden", "true");

  for (const pathData of ["M6 6l12 12", "M18 6L6 18"]) {
    const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
    path.setAttribute("d", pathData);
    icon.append(path);
  }

  closeButton.append(icon);
  header.append(title, closeButton);
  dialog.append(header);
  document.body.append(dialog);
  activeDialog = dialog;

  function close() {
    if (dialog.open) dialog.close();
  }

  function onEscape(event) {
    if (event.key !== "Escape" || !dialog.open) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    close();
  }

  closeButton.addEventListener("click", close);
  window.addEventListener("keydown", onEscape, true);
  dialog.addEventListener("cancel", (event) => {
    event.preventDefault();
    close();
  });
  dialog.addEventListener("close", () => {
    window.removeEventListener("keydown", onEscape, true);
    dialog.remove();
    activeDialog = undefined;
    (trigger?.isConnected ? trigger : previousFocus)?.focus?.({ preventScroll: true });
  }, { once: true });

  // Native modal dialogs provide focus trapping and a backdrop. Backdrop clicks
  // have no close handler, so only the X button and Escape dismiss this one.
  dialog.showModal();
  closeButton.focus();
}
