(() => {
  const secao = document.getElementById("secao-acessos");
  if (!secao) return;
  const $ = id => document.getElementById(id);
  const geral = secao.dataset.geral === "true";
  let atual = null;
  const numero = v => Number(v).toLocaleString("pt-BR", {maximumFractionDigits: 2});
  const data = v => v ? new Date(v + "T12:00:00").toLocaleDateString("pt-BR") : "—";
  const hora = v => v ? new Date(v).toLocaleString("pt-BR") : "—";
  function linha(tbody, valores) {
    const tr = document.createElement("tr");
    valores.forEach(v => { const td = document.createElement("td"); td.textContent = v; tr.append(td); });
    tbody.append(tr);
  }
  function desenhar(r) {
    $("acesso-total").textContent = numero(r.acessos);
    $("acesso-unicos").textContent = numero(r.pessoasUnicas);
    $("acesso-media-dia").textContent = numero(r.mediaDia);
    $("acesso-media-semana").textContent = numero(r.mediaSemana);
    $("acesso-media-mes").textContent = numero(r.mediaMes);
    const corpo = $("acesso-pessoas");
    corpo.replaceChildren();
    r.pessoas.forEach(p => linha(corpo, [p.nome, p.perfil, p.acessos, p.diasAtivos, hora(p.ultimoAcesso)]));
    if (!r.pessoas.length) linha(corpo, ["Nenhum registro", "—", 0, 0, "—"]);
    const diario = $("acesso-dias");
    diario.replaceChildren();
    r.dias.forEach(d => linha(diario, [data(d.data), d.acessos, d.pessoas]));
    const max = Math.max(1, ...r.dias.map(d => d.acessos));
    const grafico = $("acesso-grafico");
    grafico.replaceChildren();
    const ns = "http://www.w3.org/2000/svg";
    const svg = document.createElementNS(ns, "svg");
    svg.setAttribute("viewBox", "0 0 900 200");
    svg.setAttribute("role", "img");
    svg.setAttribute("aria-label", "Gráfico de acessos diários; valores na tabela abaixo");
    const passo = 864 / Math.max(1, r.dias.length);
    r.dias.forEach((d, i) => {
      const bar = document.createElementNS(ns, "rect");
      const h = d.acessos / max * 145;
      bar.setAttribute("x", 18 + i * passo);
      bar.setAttribute("y", 160 - h);
      bar.setAttribute("width", Math.max(1, passo * .75));
      bar.setAttribute("height", h);
      bar.setAttribute("fill", "#3984e6");
      const t = document.createElementNS(ns, "title");
      t.textContent = data(d.data) + ": " + d.acessos + " acessos";
      bar.append(t); svg.append(bar);
    });
    [0, Math.floor((r.dias.length - 1)/2), r.dias.length - 1].filter((v,i,a)=>a.indexOf(v)===i).forEach(i => {
      const t = document.createElementNS(ns, "text");
      t.setAttribute("x", Math.max(45, Math.min(855, 18 + i * passo)));
      t.setAttribute("y", "185"); t.setAttribute("text-anchor", "middle");
      t.setAttribute("fill", "currentColor"); t.setAttribute("font-size", "14");
      t.textContent = data(r.dias[i].data); svg.append(t);
    });
    grafico.append(svg);
    $("acesso-conteudo").hidden = false;
    $("acesso-exportar").disabled = false;
  }
  async function carregar(e) {
    e?.preventDefault();
    atual = null;
    $("acesso-exportar").disabled = true;
    $("acesso-conteudo").hidden = true;
    $("acesso-erro").textContent = "";
    $("acesso-gerar").disabled = true;
    try {
      const params = new URLSearchParams({inicio: $("acesso-inicio").value, fim: $("acesso-fim").value});
      atual = await apiFetch("/relatorios/acessos?" + params);
      desenhar(atual);
    } catch (err) { $("acesso-erro").textContent = err.message; }
    finally { $("acesso-gerar").disabled = false; }
  }
  $("acesso-exportar").addEventListener("click", () => {
    if (!atual) return;
    const r = atual;
    const linhas = [[geral ? "Acessos gerais" : "Participação dos operadores"], ["Período",r.inicio,r.fim],
      ["Acessos",r.acessos],["Pessoas únicas",r.pessoasUnicas],["Média diária",r.mediaDia],
      ["Média semanal (7 dias)",r.mediaSemana],["Média mensal (30 dias)",r.mediaMes],
      [],["Data","Acessos","Pessoas únicas"],...r.dias.map(d=>[d.data,d.acessos,d.pessoas]),
      [],["Nome","Perfil","Acessos","Dias ativos","Último acesso"],...r.pessoas.map(p=>[p.nome,p.perfil,p.acessos,p.diasAtivos,p.ultimoAcesso])];
    const csv = "\uFEFF" + linhas.map(l=>l.map(valorCsv).join(";")).join("\r\n");
    const url = URL.createObjectURL(new Blob([csv], {type:"text/csv;charset=utf-8"}));
    const a = document.createElement("a"); a.href=url; a.download="filalivre-acessos-"+r.inicio+"-"+r.fim+".csv"; a.click(); URL.revokeObjectURL(url);
  });
  const fim = new Date(), inicio = new Date(fim);
  inicio.setDate(inicio.getDate()-29);
  $("acesso-inicio").value = dataLocalISO(inicio);
  $("acesso-fim").value = dataLocalISO(fim);
  $("acesso-fim").max = dataLocalISO(fim);
  $("acesso-inicio").max = dataLocalISO(fim);
  $("form-acessos").addEventListener("submit", carregar);
  carregar();
})();
