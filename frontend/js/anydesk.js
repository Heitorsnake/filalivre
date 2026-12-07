const avisoEnderecoAnydesk = "Informe o ID numérico ou o alias do caixa, como caixa01@ad.";

function enderecoAnydesk(valor) {
  const entrada = (valor || "").trim();
  if (!entrada) return "";
  const endereco = entrada.replace(/^anydesk:/i, "").trim();
  if (/^[0-9\s]+$/.test(endereco)) return endereco.replace(/\s/g, "");
  if (/^[a-z0-9._-]+@[a-z0-9._-]+$/i.test(endereco)) return endereco;
  return null;
}

class FilaLivreAnyDesk extends HTMLElement {
  configurar(valor) {
    const endereco = enderecoAnydesk(valor);
    this.replaceChildren();
    if (!endereco) {
      this.className = "acesso-remoto-indisponivel";
      this.textContent = valor ? "ID AnyDesk inválido" : "Sem acesso configurado";
      return;
    }
    this.className = "acesso-remoto-acoes";
    const conectar = document.createElement("a");
    conectar.className = "btn btn-azul btn-pequeno";
    conectar.href = "anydesk:" + endereco;
    conectar.textContent = "Conectar";
    const copiar = document.createElement("button");
    copiar.className = "btn btn-cinza btn-pequeno";
    copiar.type = "button";
    copiar.textContent = "Copiar ID";
    copiar.onclick = async () => {
      try {
        await navigator.clipboard.writeText(endereco);
        mostrarToast("ID copiado", "verde");
      } catch {
        prompt("Copie o endereço para abrir no AnyDesk", endereco);
      }
    };
    this.append(conectar, copiar);
  }
}
customElements.define("filalivre-anydesk", FilaLivreAnyDesk);
