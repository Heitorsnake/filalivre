(() => {
  const abrir = document.getElementById("abrir-configuracoes");
  const painel = document.getElementById("dialog-configuracoes");
  if (!abrir || !painel) return;
  const $ = id => document.getElementById(id);
  const ler = (chave, padrao) => { try { return localStorage.getItem(chave) ?? padrao; } catch { return padrao; } };
  const salvar = (chave, valor) => { try { localStorage.setItem(chave, valor); } catch {} };
  const raiz = document.documentElement;
  const textos = {
    "pt-BR": ["Configurações","Personalize sua experiência neste dispositivo.","Aparência","Tema","Escuro","Claro","Idioma","Densidade","Confortável","Compacta","Reduzir animações","Modo econômico","Reduz atualizações secundárias em segundo plano. Alertas operacionais continuam ativos.","Conta","Fechar","Restaurar padrões","Sair da conta"],
    "es": ["Configuración","Personaliza tu experiencia en este dispositivo.","Apariencia","Tema","Oscuro","Claro","Idioma","Densidad","Cómoda","Compacta","Reducir animaciones","Modo económico","Reduce actualizaciones secundarias en segundo plano. Las alertas operativas siguen activas.","Cuenta","Cerrar","Restaurar valores","Cerrar sesión"],
    "en-US": ["Settings","Personalize your experience on this device.","Appearance","Theme","Dark","Light","Language","Density","Comfortable","Compact","Reduce animations","Economy mode","Reduces secondary background updates. Operational alerts remain active.","Account","Close","Restore defaults","Sign out"]
  };
  function traduzir() {
    const t = textos[window.idiomaAtual] || textos["pt-BR"];
    painel.querySelectorAll("[data-config-texto]").forEach(el => { el.textContent = t[Number(el.dataset.configTexto)]; });
    abrir.setAttribute("aria-label", t[0]); abrir.title = t[0];
    $("fechar-configuracoes").setAttribute("aria-label", t[14]);
  }
  function aplicar() {
    raiz.dataset.densidade = ler("filalivre-densidade","normal") === "compacta" ? "compacta" : "normal";
    raiz.dataset.movimento = ler("filalivre-movimento","normal") === "reduzido" ? "reduzido" : "normal";
    raiz.dataset.economia = ler("filalivre-economia","false") === "true" ? "true" : "false";
    $("config-densidade").value = raiz.dataset.densidade;
    $("config-movimento").checked = raiz.dataset.movimento === "reduzido";
    $("config-economia").checked = raiz.dataset.economia === "true";
    $("config-tema").value = raiz.dataset.tema === "claro" ? "claro" : "escuro";
    $("config-idioma").value = window.idiomaAtual || "pt-BR";
    traduzir();
  }
  $("config-tema").addEventListener("change", e => window.aplicarTema(e.target.value));
  $("config-idioma").addEventListener("change", e => { window.aplicarIdioma(e.target.value); traduzir(); });
  $("config-densidade").addEventListener("change", e => { salvar("filalivre-densidade",e.target.value); aplicar(); });
  $("config-movimento").addEventListener("change", e => { salvar("filalivre-movimento",e.target.checked?"reduzido":"normal"); aplicar(); });
  $("config-economia").addEventListener("change", e => { salvar("filalivre-economia",String(e.target.checked)); aplicar(); });
  $("config-restaurar").addEventListener("click", () => {
    salvar("filalivre-densidade","normal"); salvar("filalivre-movimento","normal"); salvar("filalivre-economia","false");
    window.aplicarTema("escuro"); window.aplicarIdioma("pt-BR"); aplicar();
  });
  $("config-sair").addEventListener("click", () => sair());
  abrir.addEventListener("click", () => {
    aplicar();
    const u = usuarioLogado();
    $("config-nome").textContent = u?.nome || document.getElementById("nome-usuario")?.textContent || "";
    $("config-perfil").textContent = u?.perfil || "";
    painel.showModal(); abrir.setAttribute("aria-expanded","true");
  });
  $("fechar-configuracoes").addEventListener("click", () => painel.close());
  painel.addEventListener("close", () => { abrir.setAttribute("aria-expanded","false"); abrir.focus(); });
  painel.addEventListener("click", e => { if(e.target === painel) { const r=painel.getBoundingClientRect(); if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom) painel.close(); } });
  aplicar();
})();
