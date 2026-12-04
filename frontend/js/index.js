const erro = document.getElementById("erro");
const abaLogin = document.getElementById("aba-login");
const abaCadastro = document.getElementById("aba-cadastro");
const formLogin = document.getElementById("form-login");
const formCadastro = document.getElementById("form-cadastro");
const sucesso = document.getElementById("sucesso");
const botoesIdioma = document.querySelectorAll(".idioma-opcao");

const traducoes = {
  "pt-BR": {
    titulo: "FilaLivre — Acesso",
    idioma: "Idioma",
    descricao: "Sistema de gerenciamento remoto de caixas de supermercado. Solicitações de cancelamento analisadas pelo supervisor sem deslocamento físico.",
    abaLogin: "Entrar",
    abaCadastro: "Criar conta",
    email: "E-mail",
    senha: "Senha",
    entrar: "Entrar",
    nomeCompleto: "Nome completo",
    senhaCadastro: "Senha (mínimo 6 caracteres)",
    tipoConta: "Tipo de conta",
    operador: "Operador de caixa",
    supervisor: "Supervisor / gestor do mercado",
    criarConta: "Criar conta",
    placeholderEmail: "voce@filalivre.com",
    placeholderSenha: "••••••••",
    placeholderNome: "Seu nome",
    nomeIdioma: "Português"
  },
  es: {
    titulo: "FilaLivre — Acceso",
    idioma: "Idioma",
    descricao: "Sistema de gestión remota de cajas de supermercado. Las solicitudes de cancelación son analizadas por el supervisor sin necesidad de desplazamiento.",
    abaLogin: "Iniciar sesión",
    abaCadastro: "Crear cuenta",
    email: "Correo electrónico",
    senha: "Contraseña",
    entrar: "Iniciar sesión",
    nomeCompleto: "Nombre completo",
    senhaCadastro: "Contraseña (mínimo 6 caracteres)",
    tipoConta: "Tipo de cuenta",
    operador: "Cajero",
    supervisor: "Supervisor / gerente del mercado",
    criarConta: "Crear cuenta",
    placeholderEmail: "tu@filalivre.com",
    placeholderSenha: "••••••••",
    placeholderNome: "Tu nombre",
    nomeIdioma: "Español"
  },
  "en-US": {
    titulo: "FilaLivre — Sign in",
    idioma: "Language",
    descricao: "Remote supermarket checkout management system. Cancellation requests are reviewed by a supervisor without needing to be on site.",
    abaLogin: "Sign in",
    abaCadastro: "Create account",
    email: "Email",
    senha: "Password",
    entrar: "Sign in",
    nomeCompleto: "Full name",
    senhaCadastro: "Password (at least 6 characters)",
    tipoConta: "Account type",
    operador: "Checkout operator",
    supervisor: "Supervisor / store manager",
    criarConta: "Create account",
    placeholderEmail: "you@filalivre.com",
    placeholderSenha: "••••••••",
    placeholderNome: "Your name",
    nomeIdioma: "English"
  }
};

function mudarIdioma(idioma) {
  const textos = traducoes[idioma] || traducoes["pt-BR"];
  window.idiomaAtual = idioma;
  document.querySelectorAll("[data-i18n]").forEach((elemento) => {
    elemento.textContent = textos[elemento.dataset.i18n];
  });
  document.querySelectorAll("[data-i18n-placeholder]").forEach((elemento) => {
    elemento.placeholder = textos[elemento.dataset.i18nPlaceholder];
  });
  document.querySelector(".idioma-controle").setAttribute("aria-label", textos.idioma);
  botoesIdioma.forEach((botao) => {
    const selecionado = botao.dataset.idioma === idioma;
    botao.classList.toggle("ativa", selecionado);
    botao.setAttribute("aria-pressed", String(selecionado));
    botao.title = traducoes[botao.dataset.idioma].nomeIdioma;
    botao.setAttribute("aria-label", traducoes[botao.dataset.idioma].nomeIdioma);
  });
  localStorage.setItem("filalivre-idioma", idioma);
  window.aplicarIdioma?.(idioma);
  document.documentElement.lang = idioma;
  document.title = textos.titulo;
}

botoesIdioma.forEach((botao) => {
  botao.addEventListener("click", () => mudarIdioma(botao.dataset.idioma));
});
mudarIdioma(localStorage.getItem("filalivre-idioma") || "pt-BR");

function mostrarErro(mensagem) {
  sucesso.style.display = "none";
  erro.textContent = mensagem;
  erro.style.display = "block";
}

function mostrarSucesso(mensagem) {
  erro.style.display = "none";
  sucesso.textContent = mensagem;
  sucesso.style.display = "block";
}

function limparErro() {
  erro.style.display = "none";
  sucesso.style.display = "none";
}

function trocarAba(aba) {
  abaLogin.classList.toggle("ativa", aba === "login");
  abaCadastro.classList.toggle("ativa", aba === "cadastro");
  formLogin.classList.toggle("ativo", aba === "login");
  formCadastro.classList.toggle("ativo", aba === "cadastro");
  limparErro();
}

abaLogin.addEventListener("click", () => trocarAba("login"));
abaCadastro.addEventListener("click", () => trocarAba("cadastro"));

formLogin.addEventListener("submit", async (evento) => {
  evento.preventDefault();
  limparErro();
  try {
    const usuario = await apiFetch("/auth/login", {
      method: "POST",
      body: {
        email: document.getElementById("login-email").value.trim(),
        senha: document.getElementById("login-senha").value
      }
    });
    salvarUsuario(usuario);
    window.location.href = destinoPorPerfil(usuario.perfil);
  } catch (e) {
    mostrarErro(e.message);
  }
});

const dialog = document.createElement("dialog");
dialog.setAttribute("aria-labelledby", "titulo-verificacao");
dialog.className = "config-dialog";
dialog.innerHTML = `<h2 id="titulo-verificacao">Verifique seu e-mail</h2>
<p style="margin:12px 0">Digite o código de 6 dígitos enviado para <strong id="destino-verificacao"></strong>.</p>
<form id="form-verificacao"><div class="campo"><label for="codigo-verificacao">Código de verificação</label>
<input id="codigo-verificacao" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6}" maxlength="6" required style="text-align:center;font-size:1.5rem;letter-spacing:.45em"></div>
<div class="mensagem-erro" id="erro-verificacao" role="alert"></div>
<button class="btn btn-verde" type="submit" style="width:100%">Verificar e-mail</button>
<div class="dialog-acoes"><button type="button" class="btn btn-cinza" id="reenviar-verificacao">Reenviar código</button><button type="button" class="btn btn-cinza" id="alterar-email">Alterar e-mail</button></div></form>`;
document.body.append(dialog);
let cadastroPendente = null;
let timer = null;
const reenviar = dialog.querySelector("#reenviar-verificacao");
const aviso = dialog.querySelector("#erro-verificacao");
const codigo = dialog.querySelector("#codigo-verificacao");
function esperaReenvio() {
  clearInterval(timer);
  const fim = Date.now() + 60000;
  function atualizar() {
    const segundos = Math.max(0, Math.ceil((fim - Date.now()) / 1000));
    reenviar.disabled = segundos > 0;
    reenviar.textContent = segundos ? "Reenviar em " + segundos + "s" : "Reenviar código";
    if (!segundos) clearInterval(timer);
  }
  atualizar(); timer = setInterval(atualizar, 500);
}
function erroVerificacao(e) { aviso.textContent = e.message; aviso.style.display = "block"; }
formCadastro.addEventListener("submit", async evento => {
  evento.preventDefault(); limparErro();
  const botao = formCadastro.querySelector('[type="submit"]');
  botao.disabled = true;
  try {
    cadastroPendente = {
      nome: document.getElementById("cad-nome").value.trim(),
      email: document.getElementById("cad-email").value.trim(),
      senha: document.getElementById("cad-senha").value,
      perfil: document.getElementById("cad-perfil").value
    };
    await apiFetch("/auth/cadastro", {method:"POST",body:cadastroPendente});
    dialog.querySelector("#destino-verificacao").textContent = cadastroPendente.email;
    aviso.style.display = "none"; codigo.value = "";
    dialog.showModal(); codigo.focus(); esperaReenvio();
  } catch(e) { cadastroPendente = null; mostrarErro(e.message); }
  finally { botao.disabled = false; }
});
dialog.querySelector("#form-verificacao").addEventListener("submit", async evento => {
  evento.preventDefault();
  if (!cadastroPendente) return;
  const botao = evento.target.querySelector('[type="submit"]');
  botao.disabled = true; aviso.style.display = "none";
  try {
    const resultado = await apiFetch("/auth/verificar-email", {method:"POST",body:{cadastro:cadastroPendente,codigo:codigo.value}});
    cadastroPendente = null;
    salvarUsuario(resultado.usuario);
    window.location.href = destinoPorPerfil(resultado.usuario.perfil);
  } catch(e) { erroVerificacao(e); }
  finally { botao.disabled = false; }
});
reenviar.addEventListener("click", async () => {
  if (!cadastroPendente) return;
  reenviar.disabled = true;
  try {
    await apiFetch("/auth/reenviar-verificacao", {method:"POST",body:cadastroPendente});
    codigo.value = ""; aviso.style.display = "none"; esperaReenvio();
  } catch(e) { erroVerificacao(e); reenviar.disabled = false; }
});
dialog.querySelector("#alterar-email").addEventListener("click", () => dialog.close());
dialog.addEventListener("close", () => { cadastroPendente = null; clearInterval(timer); codigo.value = ""; document.getElementById("cad-email").focus(); });
