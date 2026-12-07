const usuario = usuarioLogado();
if (!usuario) {
  window.location.href = "index.html";
} else if (usuario.perfil !== "OPERADOR") {
  window.location.href = "painel.html";
}

document.getElementById("nome-usuario").textContent = usuario.nome;

const selectCaixa = document.getElementById("select-caixa");
const chipStatus = document.getElementById("chip-status");
const totalCompra = document.getElementById("total-compra");
const qtdItensEl = document.getElementById("qtd-itens");
const tempoAtendimento = document.getElementById("tempo-atendimento");
const btnIniciar = document.getElementById("btn-iniciar");
const btnEspera = document.getElementById("btn-espera");
const btnFinalizar = document.getElementById("btn-finalizar");
const btnSolicitar = document.getElementById("btn-solicitar");
const aguardandoGestor = document.getElementById("aguardando-gestor");
const bannerDecisao = document.getElementById("banner-decisao");
const secaoCarrinho = document.getElementById("secao-carrinho");
const anydeskIdOperador = document.getElementById("anydesk-id-operador");

let caixas = [];
let caixaAtual = null;
let carrinho = [];
let valorBaseCarrinho = 0;
let qtdBaseCarrinho = 0;
let solicitacaoPendenteId = null;
let ultimaSolicitacaoDecidida = null;

async function carregarMercado() {
  const mercado = await apiFetch("/mercados/meu");
  document.getElementById("mercado-atual").textContent = mercado
    ? `${mercado.nome} · código ${mercado.codigoAcesso}`
    : "Digite o código fornecido pelo gestor para acessar um mercado.";
}

document.getElementById("form-mercado").addEventListener("submit", async (evento) => {
  evento.preventDefault();
  try {
    const campo = document.getElementById("anydesk-entrada");
    const endereco = enderecoAnydesk(campo.value);
    if (endereco === null) throw new Error(avisoEnderecoAnydesk);
    await apiFetch("/mercados/entrar", {
      method: "POST",
      body: { codigo: document.getElementById("codigo-mercado").value.trim(), anydeskId: endereco || null }
    });
    campo.value = "";
    mostrarToast("Mercado conectado", "verde");
    await carregarMercado();
    await carregarCaixas();
  } catch (e) { mostrarToast(e.message, "vermelho"); }
});

document.getElementById("form-anydesk-operador").addEventListener("submit", async (evento) => {
  evento.preventDefault();
  if (!caixaSelecionada()) return;
  try {
    const endereco = enderecoAnydesk(anydeskIdOperador.value);
    if (endereco === null) throw new Error(avisoEnderecoAnydesk);
    await apiFetch(`/caixas/${caixaAtual.id}/anydesk`, {
      method: "PUT",
      body: { anydeskId: endereco || null }
    });
    mostrarToast("ID AnyDesk atualizado", "verde");
    await carregarCaixas();
  } catch (e) { mostrarToast(e.message, "vermelho"); }
});

btnIniciar.addEventListener("click", async () => {
  if (!caixaSelecionada()) return;
  try {
    await apiFetch(`/caixas/${caixaAtual.id}/iniciar`, { method: "POST" });
    carrinho = [];
    valorBaseCarrinho = 0;
    qtdBaseCarrinho = 0;
    renderizarCarrinho();
    mostrarToast(`Você assumiu o Caixa ${String(caixaAtual.numero).padStart(2, "0")}`, "verde");
    await atualizarTudo();
  } catch (e) {
    mostrarToast(e.message, "vermelho");
  }
});

btnEspera.addEventListener("click", async () => {
  if (!caixaSelecionada()) return;
  try {
    const resposta = await apiFetch(`/caixas/${caixaAtual.id}/espera`, { method: "POST" });
    await carregarCaixas();
    renderizarStatus(resposta);
  } catch (e) {
    mostrarToast(e.message, "vermelho");
  }
});

btnFinalizar.addEventListener("click", async () => {
  if (!caixaSelecionada()) return;
  try {
    await apiFetch(`/caixas/${caixaAtual.id}/finalizar`, { method: "POST" });
    carrinho = [];
    valorBaseCarrinho = 0;
    qtdBaseCarrinho = 0;
    renderizarCarrinho();
    mostrarToast("Venda finalizada com sucesso", "verde");
    await atualizarTudo();
  } catch (e) {
    mostrarToast(e.message, "vermelho");
  }
});

btnSolicitar.addEventListener("click", () => {
  if (!caixaSelecionada()) return;
  document.getElementById("erro-solicitacao").style.display = "none";
  document.getElementById("dialog-solicitacao").showModal();
});

document.getElementById("form-solicitacao").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    await apiFetch("/solicitacoes", {
      method: "POST",
      body: {
        caixaId: caixaAtual.id,
        tipo: document.getElementById("sol-tipo").value,
        produto: document.getElementById("sol-produto").value.trim(),
        quantidade: Number(document.getElementById("sol-qtd").value),
        valor: Number(document.getElementById("sol-valor").value),
        motivo: document.getElementById("sol-motivo").value.trim()
      }
    });
    mostrarToast("Solicitação enviada ao gestor", "azul");
    document.getElementById("form-solicitacao").reset();
    await atualizarTudo();
  } catch (err) {
    const erroSol = document.getElementById("erro-solicitacao");
    erroSol.textContent = err.message;
    erroSol.style.display = "block";
    e.preventDefault();
  }
});

document.getElementById("form-item").addEventListener("submit", async (e) => {
  e.preventDefault();
  if (!atendimentoAtivo()) {
    mostrarToast("Inicie o atendimento antes de registrar produtos", "amarelo");
    return;
  }
  const nome = document.getElementById("item-nome").value.trim();
  const preco = Number(document.getElementById("item-preco").value);
  const qtd = Number(document.getElementById("item-qtd").value);
  carrinho.push({ nome, preco, qtd });
  renderizarCarrinho();
  e.target.reset();
  document.getElementById("item-qtd").value = 1;
  await sincronizarTotais();
});

async function sincronizarTotais() {
  if (!atendimentoAtivo()) return;
  try {
    await apiFetch(`/caixas/${caixaAtual.id}/totais`, {
      method: "PUT",
      body: { valorCompra: totalCarrinho(), qtdItens: itensCarrinho() }
    });
  } catch (e) { /* próxima sincronização tenta novamente */ }
}

function totalCarrinho() {
  const novoValor = carrinho.reduce((soma, item) => soma + item.preco * item.qtd, 0);
  return Math.round((valorBaseCarrinho + novoValor) * 100) / 100;
}

function itensCarrinho() {
  return qtdBaseCarrinho + carrinho.reduce((soma, item) => soma + item.qtd, 0);
}

function renderizarCarrinho() {
  const container = document.getElementById("lista-itens");
  if (carrinho.length === 0) {
    container.innerHTML = `<div class="vazio">Nenhum produto registrado ainda.</div>`;
    return;
  }
  container.innerHTML = "";
  carrinho.forEach((item, indice) => {
    const linha = document.createElement("div");
    linha.className = "item-linha";
    linha.innerHTML = `
      <span class="nome">${escapar(item.nome)}</span>
      <span>${item.qtd} × ${formatarMoeda(item.preco)}</span>
      <strong>${formatarMoeda(item.preco * item.qtd)}</strong>`;
    const botaoRemover = document.createElement("button");
    botaoRemover.className = "btn btn-vermelho btn-pequeno";
    botaoRemover.textContent = "✕";
    botaoRemover.title = "Cancelar item";
    botaoRemover.addEventListener("click", async () => {
      carrinho.splice(indice, 1);
      renderizarCarrinho();
      await sincronizarTotais();
    });
    linha.appendChild(botaoRemover);
    container.appendChild(linha);
  });
}

selectCaixa.addEventListener("change", async () => {
  localStorage.setItem("filalivre_caixa_id", selectCaixa.value);
  carrinho = [];
  const escolhido = caixas.find(c => String(c.id) === selectCaixa.value);
  valorBaseCarrinho = Number(escolhido?.valorCompra) || 0;
  qtdBaseCarrinho = Number(escolhido?.qtdItens) || 0;
  renderizarCarrinho();
  await atualizarTudo();
});

function caixaSelecionada() {
  if (!caixaAtual) {
    mostrarToast("Selecione um caixa primeiro", "amarelo");
    return false;
  }
  return true;
}

function atendimentoAtivo() {
  return Boolean(caixaAtual && caixaAtual.operadorId === usuario.id && caixaAtual.inicioAtendimento);
}

async function carregarCaixas() {
  caixas = await apiFetch("/caixas");
  const idSalvo = localStorage.getItem("filalivre_caixa_id");

  selectCaixa.innerHTML = "";
  for (const c of caixas) {
    const opcao = document.createElement("option");
    opcao.value = c.id;
    const ocupado = c.operadorNome && c.operadorId !== usuario.id;
    opcao.textContent = `Caixa ${String(c.numero).padStart(2, "0")}` +
      (c.operadorNome ? (ocupado ? ` — ${c.operadorNome}` : " — você") : " — livre");
    selectCaixa.appendChild(opcao);
  }

  const escolhido = caixas.find(c => c.operadorId === usuario.id)
    || caixas.find(c => String(c.id) === idSalvo) || caixas[0];
  if (escolhido) {
    selectCaixa.value = String(escolhido.id);
    if (!caixaAtual || caixaAtual.id !== escolhido.id) {
      carrinho = [];
      valorBaseCarrinho = Number(escolhido.valorCompra) || 0;
      qtdBaseCarrinho = Number(escolhido.qtdItens) || 0;
    }
    caixaAtual = escolhido;
  } else {
    caixaAtual = null;
  }

  document.getElementById("anydesk-operador").textContent =
    caixaAtual?.anydeskId || "Acesso remoto não configurado";
  if (document.activeElement !== anydeskIdOperador) {
    anydeskIdOperador.value = caixaAtual?.anydeskId || "";
  }
  renderizarStatus(caixaAtual);

  const minhasPendentes = await apiFetch("/solicitacoes/minhas");
  const pendenteDoCaixa = minhasPendentes.find(s =>
    s.status === "PENDENTE" && caixaAtual && s.caixaId === caixaAtual.id);

  if (pendenteDoCaixa) {
    solicitacaoPendenteId = pendenteDoCaixa.id;
    aguardandoGestor.style.display = "flex";
  } else {
    aguardandoGestor.style.display = "none";
    if (solicitacaoPendenteId) {
      const decidida = minhasPendentes.find(s => s.id === solicitacaoPendenteId)
        || minhasPendentes[0];
      if (decidida) {
        exibirDecisao(decidida);
      }
      solicitacaoPendenteId = null;
    }
  }
}

function renderizarStatus(caixa) {
  if (!caixa) {
    secaoCarrinho.hidden = true;
    anydeskIdOperador.disabled = true;
    document.querySelector("#form-anydesk-operador button").disabled = true;
    return;
  }

  chipStatus.className = `status-chip status-${caixa.status}`;
  const rotulos = {
    NORMAL: caixa.operadorNome ? "EM ATENDIMENTO" : "LIVRE",
    AGUARDANDO: "AGUARDANDO",
    SOLICITACAO: "SOLICITAÇÃO EM ANÁLISE",
    APROVACAO: "APROVAÇÃO PENDENTE"
  };
  chipStatus.textContent = rotulos[caixa.status] || caixa.status;

  totalCompra.textContent = formatarMoeda(caixa.valorCompra);
  qtdItensEl.textContent = caixa.qtdItens;
  tempoAtendimento.textContent = tempoDecorrido(caixa.inicioAtendimento);

  const meuAtendimento = caixa.operadorId === usuario.id;
  const bloqueadoPorSolicitacao = caixa.status === "SOLICITACAO" || caixa.status === "APROVACAO";

  secaoCarrinho.hidden = !meuAtendimento || !caixa.inicioAtendimento;
  anydeskIdOperador.disabled = Boolean(caixa.operadorNome && !meuAtendimento);
  document.querySelector("#form-anydesk-operador button").disabled = anydeskIdOperador.disabled;
  btnEspera.disabled = !meuAtendimento || bloqueadoPorSolicitacao;
  btnFinalizar.disabled = !meuAtendimento || bloqueadoPorSolicitacao;
  btnSolicitar.disabled = !meuAtendimento || bloqueadoPorSolicitacao;
  btnIniciar.disabled = Boolean(caixa.operadorId) || bloqueadoPorSolicitacao;
}

function exibirDecisao(solicitacao) {
  const aprovada = solicitacao.status === "APROVADA";
  bannerDecisao.className = `banner-decisao ${aprovada ? "banner-aprovada" : "banner-recusada"}`;
  bannerDecisao.style.display = "flex";
  bannerDecisao.innerHTML = `
    <span style="font-size:1.6rem">${aprovada ? "✔" : "✖"}</span>
    <div>
      Solicitação de "${escapar(solicitacao.produto)}" foi
      ${aprovada ? "<u>APROVADA</u>" : "<u>RECUSADA</u>"} pelo gestor
      ${solicitacao.decididoPorNome ? `(${escapar(solicitacao.decididoPorNome)})` : ""}.
      ${aprovada ? "Você já pode concluir a operação." : "A operação não será autorizada."}
      <div><button class="btn btn-cinza btn-pequeno" id="fechar-banner">Fechar</button></div>
    </div>`;
  document.getElementById("fechar-banner").addEventListener("click", () => {
    bannerDecisao.style.display = "none";
  });
  setTimeout(() => { bannerDecisao.style.display = "none"; }, 15000);
  window.scrollTo({ top: 0, behavior: "smooth" });
}

async function atualizarTudo() {
  await carregarCaixas();
}

(async function iniciar() {
  try {
    await carregarMercado();
    await carregarCaixas();
  } catch (e) {
    mostrarToast(e.message, "vermelho");
  }
})();

let consultaPeriodicaEmAndamento = false;
setInterval(async () => {
  if (consultaPeriodicaEmAndamento) return;
  consultaPeriodicaEmAndamento = true;
  try { await carregarCaixas(); }
  finally { consultaPeriodicaEmAndamento = false; }
}, 3000);
