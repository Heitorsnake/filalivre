package com.filalivre.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EmailVerificacao {
    @org.springframework.beans.factory.annotation.Value("${EMAILJS_SERVICE_ID:}")
    private String emailServiceId;
    @org.springframework.beans.factory.annotation.Value("${EMAILJS_TEMPLATE_ID:}")
    private String emailTemplateId;
    @org.springframework.beans.factory.annotation.Value("${EMAILJS_PUBLIC_KEY:}")
    private String emailPublicKey;
    @org.springframework.beans.factory.annotation.Value("${EMAILJS_PRIVATE_KEY:}")
    private String emailPrivateKey;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EmailVerificacao.class);
    private final java.net.http.HttpClient mailClient = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5)).build();

    public void enviar(String email, String codigo, java.time.Instant expiracao) {
        if (emailServiceId.isBlank() || emailTemplateId.isBlank() || emailPublicKey.isBlank() || emailPrivateKey.isBlank()) {
            log.warn("EmailJS: configuração incompleta (service={}, template={}, public={}, private={})",
                    !emailServiceId.isBlank(), !emailTemplateId.isBlank(), !emailPublicKey.isBlank(), !emailPrivateKey.isBlank());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Envio de e-mail ainda não configurado");
        }
        try {
            String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of(
                    "service_id", emailServiceId, "template_id", emailTemplateId, "user_id", emailPublicKey,
                    "accessToken", emailPrivateKey, "template_params", java.util.Map.of(
                            "to_email", email, "email", email, "code", codigo, "passcode", codigo,
                            "time", java.time.format.DateTimeFormatter.ofPattern("HH:mm").withZone(
                                    java.time.ZoneId.of("America/Sao_Paulo")).format(expiracao) + " (Brasília)")));
            var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://api.emailjs.com/api/v1.0/email/send"))
                    .timeout(java.time.Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString(json)).build();
            var resp = mailClient.send(req, java.net.http.HttpResponse.BodyHandlers.discarding());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("EmailJS recusou envio: HTTP {}", resp.statusCode());
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Não foi possível enviar o código (EmailJS: " + resp.statusCode() + ").");
            }
            log.info("EmailJS aceitou o envio do código de verificação");
        } catch (java.io.IOException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Serviço de e-mail indisponível");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Envio interrompido");
        }
    }

}
