const avisoEnderecoAnydesk = "Informe o ID numérico ou o alias do caixa, como caixa01@ad.";

function enderecoAnydesk(valor) {
  const entrada = (valor || "").trim();
  if (!entrada) return "";
  const endereco = entrada.replace(/^anydesk:/i, "").trim();
  if (/^[0-9\s]+$/.test(endereco)) return endereco.replace(/\s/g, "");
  if (/^[a-z0-9._-]+@[a-z0-9._-]+$/i.test(endereco)) return endereco;
  return null;
}
