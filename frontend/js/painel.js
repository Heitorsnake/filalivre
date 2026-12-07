const usuario = usuarioLogado();
if (!usuario) {
  window.location.href = "index.html";
} else if (usuario.perfil === "OPERADOR") {
  window.location.href = "caixa.html";
} else if (usuario.perfil === "ADMINISTRADOR") {
  window.location.href = "admin.html";
}

const podeDecidir = ["SUPERVISOR", "GERENTE"].includes(usuario?.perfil);
const rotulosAcao = {
  LOGIN: "Login",
  INICIO_ATENDIMENTO: "Início de atendimento",
  FIM_ATENDIMENTO: "Fim de atendimento",
  CAIXA_EM_ESPERA: "Caixa em espera",
  ESPERA_REMOVIDA: "Espera removida",
  SOLICITACAO_CRIADA: "Solicitação enviada",
  ANALISE_INICIADA: "Análise iniciada",
  SOLICITACAO_APROVADA: "Solicitação APROVADA",
  SOLICITACAO_RECUSADA: "Solicitação RECUSADA",
  USUARIO_CRIADO: "Usuário criado",
  USUARIO_ATIVADO: "Usuário ativado",
  USUARIO_DESATIVADO: "Usuário desativado"
};

let idsPendentesAnteriores = new Set();

document.getElementById("nome-usuario").textContent = usuario.nome;
document.getElementById("perfil-usuario").textContent = usuario.perfil;

const secaoMercado = document.getElementById("secao-mercado");
if (!["SUPERVISOR", "GERENTE"].includes(usuario.perfil)) {
  secaoMercado.style.display = "none";
} else {
  carregarMercadoGestor();
  document.getElementById("form-mercado").addEventListener("submit", async (evento) => {
    evento.preventDefault();
    const erro = document.getElementById("erro-mercado");
    erro.style.display = "none";
    try {
      const mercado = await apiFetch("/mercados", {
        method: "POST",
        body: { nome: document.getElementById("nome-mercado").value.trim() }
      });
      mostrarMercado(mercado);
      mostrarToast("Mercado cadastrado. Compartilhe o código com os operadores.", "verde");
    } catch (e) {
      erro.textContent = e.message;
      erro.style.display = "block";
    }
  });
}

async function carregarMercadoGestor() {
  try {
    const mercado = await apiFetch("/mercados/meu");
    if (mercado) mostrarMercado(mercado);
  } catch (e) { /* o formulário continua disponível */ }
}

function mostrarMercado(mercado) {
  document.getElementById("mercado-resumo").textContent =
    mercado.nome;
  const codigo = document.getElementById("codigo-compartilhar");
  codigo.textContent = mercado.codigoAcesso;
  codigo.hidden = false;
  document.getElementById("nome-mercado").value = mercado.nome;
}

async function carregarResumo() {
  try {
    const resumo = await apiFetch("/relatorios/resumo");
    document.getElementById("res-pendentes").textContent = resumo.pendentes;
    document.getElementById("res-aprovadas").textContent = resumo.aprovadas;
    document.getElementById("res-recusadas").textContent = resumo.recusadas;
    document.getElementById("res-tempo").textContent =
      resumo.tempoMedioDecisaoMinutos > 0 ? `${resumo.tempoMedioDecisaoMinutos} min` : "–";
    const atencao = (resumo.caixasPorStatus.SOLICITACAO || 0) + (resumo.caixasPorStatus.APROVACAO || 0)
      + (resumo.caixasPorStatus.AGUARDANDO || 0);
    document.getElementById("res-atencao").textContent = atencao;
  } catch (e) {
    mostrarToast(e.message || "Não foi possível carregar o resumo.", "vermelho");
  }
}

async function carregarPendentes() {
  try {
    const pendentes = await apiFetch("/solicitacoes/pendentes");
    atualizarStatusConexao("conectada");
    const container = document.getElementById("lista-pendentes");

    const idsNovos = new Set(pendentes.map(s => s.id));
    for (const s of pendentes) {
      if (!idsPendentesAnteriores.has(s.id) && idsPendentesAnteriores.size >= 0 && jaCarregouPrimeiraVez) {
        mostrarToast(`Nova solicitação no Caixa ${String(s.caixaNumero).padStart(2, "0")}: ${s.tipo.toLowerCase()} de "${s.produto}"`, "amarelo");
        piscarTitulo(true);
      }
    }
    idsPendentesAnteriores = idsNovos;
    jaCarregouPrimeiraVez = true;
    if (pendentes.length === 0) piscarTitulo(false);

    if (pendentes.length === 0) {
      container.innerHTML = `<div class="aviso-vazio">Nenhuma solicitação pendente. Tudo sob controle.</div>`;
      return;
    }

    container.innerHTML = "";
    for (const s of pendentes) {
      const cartao = document.createElement("div");
      cartao.className = "solicitacao-card";
      cartao.innerHTML = `
        <div class="sol-principal">
          <span class="sol-caixa">Caixa ${String(s.caixaNumero).padStart(2, "0")}</span>
          <span class="sol-tipo">${rotuloTipo(s.tipo)}</span>
          <div class="sol-produto"><strong>${escapar(s.produto)}</strong> — ${formatarMoeda(s.valor)} (${s.quantidade} un)</div>
          <div class="sol-meta">
            Operador: <strong>${escapar(s.operadorNome)}</strong>
            · Solicitado às ${formatarDataHora(s.criadoEm)}
            ${s.motivo ? `· Motivo: ${escapar(s.motivo)}` : ""}
          </div>
        </div>
        <div class="sol-acoes">
          <button class="btn btn-azul btn-pequeno" data-analisar="${s.id}">Analisar</button>
          <button class="btn btn-verde btn-pequeno" data-aprovar="${s.id}">Aprovar</button>
          <button class="btn btn-vermelho btn-pequeno" data-recusar="${s.id}">Recusar</button>
        </div>`;
      container.appendChild(cartao);
    }

    container.querySelectorAll("[data-aprovar]").forEach(b =>
      b.addEventListener("click", () => decidir(b.dataset.aprovar, true)));
    container.querySelectorAll("[data-recusar]").forEach(b =>
      b.addEventListener("click", () => decidir(b.dataset.recusar, false)));
    container.querySelectorAll("[data-analisar]").forEach(b =>
      b.addEventListener("click", () => analisar(b.dataset.analisar)));
  } catch (e) {
    atualizarStatusConexao("desconectada");
  }
}

let jaCarregouPrimeiraVez = false;

function atualizarStatusConexao(status) {
  const indicador = document.getElementById("status-conexao");
  const rotulos = {
    conectada: "Conectado ao painel remoto",
    desconectada: "Sem conexão com o servidor"
  };
  indicador.className = `status-conexao ${status}`;
  indicador.textContent = rotulos[status];
}

function rotuloTipo(tipo) {
  return { CANCELAMENTO: "Cancelamento" }[tipo] || "Tipo legado";
}

function escapar(texto) {
  const div = document.createElement("div");
  div.textContent = texto ?? "";
  return div.innerHTML;
}

async function analisar(id) {
  try {
    await apiFetch(`/solicitacoes/${id}/analisar`, { method: "POST" });
    mostrarToast("Análise registrada. O caixa está em aprovação.", "azul");
    Promise.all([carregarPendentes(), carregarCaixas()]);
  } catch (e) {
    mostrarToast(e.message, "vermelho");
  }
}

async function decidir(id, aprovar) {
  try {
    await apiFetch(`/solicitacoes/${id}/decidir`, { method: "POST", body: { aprovar } });
    mostrarToast(aprovar ? "Solicitação aprovada e comunicada ao caixa." : "Solicitação recusada.",
      aprovar ? "verde" : "vermelho");
    Promise.all([carregarPendentes(), carregarCaixas(), carregarHistorico(), carregarResumo()]);
  } catch (e) {
    mostrarToast(e.message, "vermelho");
  }
}

async function carregarCaixas() {
  try {
    const caixas = await apiFetch("/caixas");
    const grid = document.getElementById("grid-caixas");
    const listaAcessoRemoto = document.getElementById("lista-acesso-remoto");
    grid.innerHTML = "";
    listaAcessoRemoto.innerHTML = "";
    if (!caixas.length) grid.textContent = "Aguardando o primeiro operador entrar com o código do mercado.";
    for (const c of caixas) {
      const endereco = enderecoAnydesk(c.anydeskId);
      const acessoRemoto = document.createElement("div");
      acessoRemoto.className = "acesso-remoto-item";
      acessoRemoto.innerHTML = `
        <div>
          <strong>Caixa ${String(c.numero).padStart(2, "0")}</strong>
          <span>${escapar(c.operadorNome || c.localizacao || "Operador não identificado")}</span>
        </div>
        <div class="acesso-remoto-destino">
          <span class="anydesk-rotulo">ID AnyDesk</span>
          <strong>${c.anydeskId ? escapar(c.anydeskId) : "Não configurado"}</strong>
        </div>
        <div class="acesso-remoto-acoes">
          ${endereco ? `<a class="btn btn-azul btn-pequeno" href="anydesk:${endereco}">Conectar</a>
            <button type="button" class="btn btn-cinza btn-pequeno" data-copiar-anydesk>Copiar ID</button>` : `<span class="acesso-remoto-indisponivel">${c.anydeskId ? "ID AnyDesk inválido" : "Sem acesso configurado"}</span>`}
          ${["SUPERVISOR", "GERENTE"].includes(usuario?.perfil) ? `<button type="button" class="btn btn-cinza btn-pequeno" data-editar-anydesk="${c.id}">${c.anydeskId ? "Editar ID" : "Adicionar ID"}</button>` : ""}
        </div>`;
      acessoRemoto.querySelector("[data-copiar-anydesk]")?.addEventListener("click", async () => {
        try {
          await navigator.clipboard.writeText(endereco);
          mostrarToast("ID copiado", "verde");
        } catch {
          prompt("Copie o endereço para abrir no AnyDesk", endereco);
        }
      });
      listaAcessoRemoto.appendChild(acessoRemoto);

      const cartao = document.createElement("div");
      cartao.className = `caixa-card borda-${c.status}`;
      cartao.innerHTML = `
        <div class="caixa-numero">Caixa ${String(c.numero).padStart(2, "0")}</div>
        <span class="status-chip status-${c.status}">${c.solicitacaoPendente ? c.status + " • PENDENTE" : c.status}</span>
        <div class="caixa-detalhe"><span>Localização</span><strong>${escapar(c.localizacao || "Não informada")}</strong></div>
        <div class="caixa-detalhe"><span>Valor da compra</span><strong>${formatarMoeda(c.valorCompra)}</strong></div>
        <div class="caixa-detalhe"><span>Itens</span><strong>${c.qtdItens}</strong></div>
        <div class="caixa-detalhe"><span>Operador</span><strong>${c.operadorNome ? escapar(c.operadorNome) : "—"}</strong></div>
        <div class="caixa-detalhe"><span>Tempo de atendimento</span><strong>${tempoDecorrido(c.inicioAtendimento)}</strong></div>
        ${["SUPERVISOR", "GERENTE"].includes(usuario?.perfil) ? `<div class="dialog-acoes"><button class="btn btn-cinza btn-pequeno" data-editar-caixa="${c.id}">Editar local</button><button class="btn btn-vermelho btn-pequeno" data-desativar-caixa="${c.id}">Desativar</button></div>` : ""}`;
      grid.appendChild(cartao);
    }
    grid.querySelectorAll("[data-editar-caixa]").forEach(botao => botao.addEventListener("click", () => editarCaixa(botao.dataset.editarCaixa)));
    listaAcessoRemoto.querySelectorAll("[data-editar-anydesk]").forEach(botao => botao.addEventListener("click", () => {
      const caixa = caixas.find(item => String(item.id) === botao.dataset.editarAnydesk);
      if (caixa) editarAnydesk(caixa);
    }));
    grid.querySelectorAll("[data-desativar-caixa]").forEach(botao => botao.addEventListener("click", () => desativarCaixa(botao.dataset.desativarCaixa)));
  } catch (e) {
    mostrarToast(e.message || "Não foi possível carregar as caixas.", "vermelho");
  }
}

async function editarAnydesk(caixa) {
  const anydeskId = prompt("ID ou endereço AnyDesk do computador do caixa (deixe vazio para remover):", caixa.anydeskId || "");
  if (anydeskId === null) return;
  try {
    const endereco = enderecoAnydesk(anydeskId);
    if (endereco === null) throw new Error(avisoEnderecoAnydesk);
    await apiFetch(`/caixas/${caixa.id}`, {
      method: "PATCH",
      body: { localizacao: caixa.localizacao || "Não informada", anydeskId: endereco }
    });
    mostrarToast(anydeskId.trim() ? "Acesso AnyDesk atualizado" : "Acesso AnyDesk removido", "verde");
    carregarCaixas();
  } catch (e) { mostrarToast(e.message, "vermelho"); }
}

async function editarCaixa(id) {
  const localizacao = prompt("Nova localização do caixa:");
  if (!localizacao?.trim()) return;
  try {
    await apiFetch(`/caixas/${id}`, { method: "PATCH", body: { localizacao: localizacao.trim() } });
    mostrarToast("Localização atualizada", "verde");
    carregarCaixas();
  } catch (e) { mostrarToast(e.message, "vermelho"); }
}

async function desativarCaixa(id) {
  if (!confirm("Desativar este caixa? O número será preservado no histórico.")) return;
  try {
    await apiFetch(`/caixas/${id}`, { method: "DELETE" });
    mostrarToast("Caixa desativado", "verde");
    carregarCaixas();
  } catch (e) { mostrarToast(e.message, "vermelho"); }
}

async function carregarHistorico() {
  try {
    const registros = await apiFetch("/historico");
    const corpo = document.getElementById("corpo-historico");
    corpo.innerHTML = registros.slice(0, 30).map(r => `
      <tr>
        <td data-label="Momento">${formatarDataHora(r.momento)}</td>
        <td data-label="Usuário">${escapar(r.usuarioNome)}</td>
        <td data-label="Caixa">${r.caixaNumero ? "Caixa " + String(r.caixaNumero).padStart(2, "0") : "—"}</td>
        <td data-label="Ação">${rotulosAcao[r.acao] || r.acao}</td>
        <td data-label="Detalhes">${escapar(r.detalhes)}</td>
      </tr>`).join("");
  } catch (e) {
    mostrarToast(e.message || "Não foi possível carregar o histórico.", "vermelho");
  }
}

let tituloOriginal = document.title;
let intervaloPiscar = null;

function piscarTitulo(ativar) {
  if (ativar && !intervaloPiscar) {
    let alternar = false;
    intervaloPiscar = setInterval(() => {
      document.title = alternar ? "(1) Solicitação! — FILALIVRE" : tituloOriginal;
      alternar = !alternar;
    }, 1000);
  } else if (!ativar && intervaloPiscar) {
    clearInterval(intervaloPiscar);
    intervaloPiscar = null;
    document.title = tituloOriginal;
  }
}

carregarResumo();
carregarPendentes().then(carregarCaixas).then(carregarHistorico);

let atualizandoOperacao = false;
let atualizandoResumo = false;
let ultimoResumo = 0;
setInterval(async () => {
  if (atualizandoOperacao) return;
  atualizandoOperacao = true;
  try { await Promise.all([carregarPendentes(), carregarCaixas()]); }
  finally { atualizandoOperacao = false; }
}, 3000);
async function atualizarResumoPeriodico() {
  const economia = document.documentElement.dataset.economia === "true";
  if (atualizandoResumo || (economia && document.hidden) ||
      Date.now() - ultimoResumo < (economia ? 24000 : 8000)) return;
  atualizandoResumo = true;
  ultimoResumo = Date.now();
  try { await Promise.all([carregarResumo(), carregarHistorico()]); }
  finally { atualizandoResumo = false; }
}
setInterval(atualizarResumoPeriodico, 8000);
document.addEventListener("visibilitychange", () => {
  if (!document.hidden) { ultimoResumo = 0; atualizarResumoPeriodico(); }
});
