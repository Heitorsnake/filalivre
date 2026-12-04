(() => {
  if ("serviceWorker" in navigator) window.addEventListener("load", () => navigator.serviceWorker.register("/sw.js").catch(error => console.warn("PWA:", error)));
  if (matchMedia("(display-mode: standalone)").matches || navigator.standalone) return;
  let promptEvent;
  const button = document.createElement("button");
  button.type = "button";
  button.className = "btn btn-verde";
  button.textContent = "Instalar FilaLivre";
  button.style.cssText = "position:fixed;bottom:calc(16px + env(safe-area-inset-bottom));right:16px;z-index:1000;max-width:calc(100% - 32px);box-shadow:0 4px 16px #0003";
  window.addEventListener("beforeinstallprompt", event => {
    event.preventDefault(); promptEvent = event; document.body.append(button);
  });
  button.addEventListener("click", async () => {
    if (promptEvent) {
      const event = promptEvent; promptEvent = null;
      await event.prompt(); button.remove();
    } else {
      alert("No Safari, toque em Compartilhar e depois em Adicionar à Tela de Início.");
    }
  });
  window.addEventListener("appinstalled", () => button.remove());
  if (/iPad|iPhone|iPod/.test(navigator.userAgent) && /Safari/.test(navigator.userAgent)) document.body.append(button);
})();