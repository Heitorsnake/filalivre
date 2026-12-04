const API = window.FILALIVRE_API_URL || "/api";
let csrfToken = null;
let csrfPromise = null;

async function obterTokenCsrf() {
  if (!csrfPromise) {
    csrfPromise = fetch(API + "/auth/csrf", { credentials: "include" })
      .then(async resposta => {
        if (!resposta.ok) throw new Error("Não foi possível iniciar uma sessão segura.");
        const dados = await resposta.json();
        csrfToken = dados.token;
      })
      .finally(() => { csrfPromise = null; });
  }
  await csrfPromise;
}

async function apiFetch(path, options = {}) {
  const method = (options.method || "GET").toUpperCase();
  const config = {
    method,
    credentials: "include",
    headers: {}
  };
  if (!["GET", "HEAD", "OPTIONS", "TRACE"].includes(method)) {
    if (!csrfToken) await obterTokenCsrf();
    config.headers["X-XSRF-TOKEN"] = csrfToken;
  }
  if (options.body !== undefined) {
    config.headers["Content-Type"] = "application/json";
    config.body = JSON.stringify(options.body);
  }
  const resposta = await fetch(API + path, config);

  if (resposta.status === 401 && !path.startsWith("/auth/")) {
    localStorage.removeItem("filalivre_usuario");
    window.location.href = "index.html";
    throw new Error("Sessão expirada. Faça login novamente.");
  }
  if (!resposta.ok) {
    let mensagem = "Erro " + resposta.status;
    try {
      const dados = await resposta.json();
      if (dados.erro) mensagem = dados.erro;
    } catch (e) { /* corpo sem JSON */ }
    throw new Error(mensagem);
  }
  if (resposta.status === 204) return null;
  const conteudo = await resposta.text();
  return conteudo ? JSON.parse(conteudo) : null;
}

function usuarioLogado() {
  try {
    return JSON.parse(localStorage.getItem("filalivre_usuario"));
  } catch (e) {
    return null;
  }
}

function salvarUsuario(usuario) {
  localStorage.setItem("filalivre_usuario", JSON.stringify(usuario));
}

function destinoPorPerfil(perfil) {
  if (perfil === "OPERADOR") return "caixa.html";
  if (perfil === "ADMINISTRADOR") return "admin.html";
  return "painel.html";
}

function sair() {
  apiFetch("/auth/logout", { method: "POST" }).finally(() => {
    csrfToken = null;
    localStorage.removeItem("filalivre_usuario");
    window.location.href = "index.html";
  });
}

function formatarMoeda(valor) {
  const locale = window.idiomaAtual === "es" ? "es-ES" : "pt-BR";
  return Number(valor).toLocaleString(locale, { style: "currency", currency: "BRL" });
}

const FUSO_BRASILIA = "America/Sao_Paulo";
function instanteBrasilia(iso) {
  if (typeof iso === "string" && /^\d{4}-\d{2}-\d{2}T/.test(iso) && !/(Z|[+-]\d{2}:?\d{2})$/i.test(iso)) {
    return new Date(iso + "-03:00");
  }
  return new Date(iso);
}
function diaBrasilia(instante = new Date()) {
  const partes = new Intl.DateTimeFormat("en-CA", {timeZone:FUSO_BRASILIA,year:"numeric",month:"2-digit",day:"2-digit"}).formatToParts(instante);
  const obter = tipo => partes.find(p => p.type === tipo).value;
  return obter("year") + "-" + obter("month") + "-" + obter("day");
}
function diaBrasiliaAnterior(dias) {
  const d = new Date(diaBrasilia() + "T12:00:00-03:00");
  d.setUTCDate(d.getUTCDate() - dias);
  return diaBrasilia(d);
}
function formatarDataHora(iso) {
  if (!iso) return "-";
  const locale = window.idiomaAtual === "es" ? "es-ES" : "pt-BR";
  return instanteBrasilia(iso).toLocaleString(locale, {
    timeZone: FUSO_BRASILIA,
    day: "2-digit", month: "2-digit",
    hour: "2-digit", minute: "2-digit"
  });
}

function tempoDecorrido(inicioIso) {
  if (!inicioIso) return "-";
  const segundos = Math.max(0, Math.floor((Date.now() - instanteBrasilia(inicioIso)) / 1000));
  const m = String(Math.floor(segundos / 60)).padStart(2, "0");
  const s = String(segundos % 60).padStart(2, "0");
  return `${m}:${s}`;
}

function mostrarToast(mensagem, tipo = "azul") {
  let container = document.getElementById("toasts");
  if (!container) {
    container = document.createElement("div");
    container.id = "toasts";
    document.body.appendChild(container);
  }
  const toast = document.createElement("div");
  toast.className = `toast toast-${tipo}`;
  toast.textContent = mensagem;
  container.appendChild(toast);
  setTimeout(() => toast.remove(), 6000);
}
