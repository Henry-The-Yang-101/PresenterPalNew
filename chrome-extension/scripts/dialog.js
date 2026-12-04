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

  const body = document.createElement("div");
  body.className = "presenter-pal-dialog-body";
  const status = document.createElement("p");
  status.setAttribute("role", "status");
  const code = document.createElement("div");
  code.className = "presenter-pal-code";
  code.setAttribute("aria-label", "Pairing code");
  const instructions = document.createElement("p");
  const requests = document.createElement("div");
  const error = document.createElement("p");
  error.className = "presenter-pal-error";
  error.setAttribute("role", "alert");
  const presentationStatus = document.createElement("p");
  presentationStatus.className = "presenter-pal-presentation-status";
  const progress = document.createElement("div");
  progress.className = "presenter-pal-progress";
  progress.setAttribute("role", "progressbar");
  progress.setAttribute("aria-label", "Slide preview progress");
  progress.setAttribute("aria-valuemin", "0");
  progress.hidden = true;
  const progressFill = document.createElement("div");
  progressFill.className = "presenter-pal-progress-fill";
  progress.append(progressFill);
  const previewImage = document.createElement("img");
  previewImage.alt = "Current slide static preview";
  previewImage.style.cssText = "width:100%;max-height:220px;object-fit:contain";
  previewImage.hidden = true;
  const action = document.createElement("button");
  action.type = "button";
  action.className = "presenter-pal-action";
  body.append(status, code, instructions, presentationStatus, progress, previewImage, requests, error, action);
  const toast = document.createElement("div");
  toast.className = "presenter-pal-toast";
  toast.setAttribute("role", "status");
  toast.setAttribute("aria-live", "polite");
  toast.setAttribute("aria-atomic", "true");
  toast.hidden = true;
  body.append(toast);
  dialog.append(body);

  let port;
  let state;
  let busy = false;
  let disposed = false;
  let expiryInterval;
  let toastTimeout;

  function clearToast() {
    clearTimeout(toastTimeout);
    toast.hidden = true;
    toast.replaceChildren();
  }

  function showSlideToast(command) {
    const label = command === "slide.next" ? "Next slide" : command === "slide.previous" ? "Previous slide" : null;
    if (!label || disposed || !state?.approved || state.status !== "ready") return;
    clearToast();
    toast.replaceChildren(document.createTextNode(label));
    toast.hidden = false;
    toastTimeout = setTimeout(clearToast, 3_000);
  }

  function command(message) {
    busy = true;
    render();
    try { port.postMessage(message); }
    catch {
      busy = false;
      error.textContent = "The extension was reloaded. Refresh this Slides tab to reconnect.";
    }
  }

  function render() {
    if (!state) {
      status.textContent = "Connecting to Presenter Pal…";
      action.hidden = true;
      return;
    }
    const ready = state.status === "ready";
    const hasSession = ["connecting", "reconnecting", "ready"].includes(state.status);
    status.textContent = state.status === "creating" ? "Creating your pairing code…"
      : state.status === "connecting" ? "Authenticating desktop connection…"
      : state.status === "reconnecting" ? "Reconnecting to Presenter Pal…"
      : ready && state.approved ? (state.peerConnected ? `Connected to ${state.phoneLabel || "your phone"}` : "Phone approved · waiting for phone connection")
      : ready ? "Ready to pair" : "Pair your phone";
    status.hidden = !status.textContent;
    code.hidden = !ready || state.approved;
    code.textContent = state.code ?? "";
    const remaining = Math.max(0, Math.ceil((state.codeExpiresAt - Date.now()) / 60_000));
    instructions.textContent = ready && !state.approved
      ? `Enter this code on your phone. Expires in ${remaining} ${remaining === 1 ? "minute" : "minutes"}.`
      : state.approved ? ""
      : "Open Presenter Pal on your phone to pair with this presentation.";
    instructions.hidden = !instructions.textContent;
    const presenting = state.presentation?.mode === "presenting";
    presentationStatus.textContent = !state.approved ? "" : state.presentationError || (ready && !state.presentationSupported ? "Backend update required for previews and slide synchronization." : presenting
      ? `Slide ${state.presentation.slideNumber} of ${state.presentation.slideCount} · ${state.previewStatus || "Preparing static preview…"}`
      : state.previewStatus || "Preparing phone previews…");
    const { done, total } = state.previewProgress ?? {};
    progress.hidden = !state.approved || !total || !!state.presentationError;
    if (!progress.hidden) {
      progress.setAttribute("aria-valuemax", String(total));
      progress.setAttribute("aria-valuenow", String(done));
      progressFill.style.width = `${Math.min(100, (done / total) * 100)}%`;
    }
    previewImage.hidden = !presenting || !state.preview;
    if (state.preview && previewImage.getAttribute("src") !== state.preview) previewImage.src = state.preview;
    error.textContent = state.error;
    action.hidden = state.status === "creating";
    action.textContent = hasSession ? "End session" : "Create new code";
    action.disabled = busy;
    if (!ready || !state.approved) clearToast();

    // Rebuild only when requests change so heartbeat/presence updates do not
    // discard the keyboard focus on Approve/Reject.
    const signature = JSON.stringify(state.requests);
    if (requests.dataset.signature !== signature) {
      requests.dataset.signature = signature;
      requests.replaceChildren();
      for (const request of state.requests) {
        const panel = document.createElement("section");
        panel.className = "presenter-pal-request";
        const label = document.createElement("h3");
        label.textContent = request.deviceLabel;
        const hint = document.createElement("p");
        hint.textContent = "Approve only if this phrase matches the one on your phone:";
        const phrase = document.createElement("strong");
        phrase.textContent = request.matchingPhrase;
        const controls = document.createElement("div");
        controls.className = "presenter-pal-request-actions";
        for (const approved of [false, true]) {
          const button = document.createElement("button");
          button.type = "button";
          button.className = "presenter-pal-action";
          button.textContent = approved ? "Approve" : "Reject";
          button.addEventListener("click", () => command({ type: "decision", requestId: request.requestId, approved }));
          controls.append(button);
        }
        panel.append(label, hint, phrase, controls);
        requests.append(panel);
      }
    }
    for (const button of requests.querySelectorAll("button")) button.disabled = busy || !ready;
  }

  action.addEventListener("click", () => command({ type: ["connecting", "reconnecting", "ready"].includes(state?.status) ? "end" : "start" }));
  try {
    port = chrome.runtime.connect({ name: "presenter-pal" });
    port.onMessage.addListener(message => {
      if (message.type === "slide") { showSlideToast(message.command); return; }
      if (message.type === "state") state = message.state;
      if (message.type === "complete") busy = false;
      if (message.type === "error") {
        busy = false;
        state = { status: "ended", requests: [], error: message.error };
      }
      render();
    });
    port.onDisconnect.addListener(() => {
      void chrome.runtime.lastError;
      if (disposed) return;
      busy = false;
      state = { status: "ended", requests: [], error: "The extension connection was interrupted. Close this dialog and reopen it; refresh the tab if you reloaded the extension." };
      render();
      action.disabled = true;
    });
    command({ type: "start" });
    expiryInterval = setInterval(render, 30_000);
  } catch {
    state = { status: "ended", requests: [], error: "The extension was reloaded. Refresh this Slides tab to reconnect." };
    render();
    action.disabled = true;
  }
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
    disposed = true;
    clearInterval(expiryInterval);
    clearToast();
    port?.disconnect();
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
