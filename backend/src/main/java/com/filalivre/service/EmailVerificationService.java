package com.filalivre.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.filalivre.dto.CadastroRequest;
import com.filalivre.repository.UsuarioRepository;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EmailVerificationService {
    private static final String KEY = "filalivre.email.challenge";
    private final SecureRandom random = new SecureRandom();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final ObjectMapper mapper;
    private final PasswordEncoder encoder;
    private final UsuarioRepository usuarios;
    private final String apiKey;
    private final String from;
    // Bounded, process-local limits supplement the session cooldown.
    private final java.util.LinkedHashMap<String, Janela> limites = new java.util.LinkedHashMap<>();
    private record Janela(long inicio, int envios) {}

    private synchronized void limitar(String chave, long agora, int maximo) {
        limites.entrySet().removeIf(e -> agora - e.getValue().inicio() >= 3600000);
        Janela anterior = limites.get(chave);
        if (anterior == null && limites.size() >= 20000)
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Limite temporário de verificações. Tente novamente.");
        if (anterior != null && anterior.envios() >= maximo)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Limite de envios atingido. Tente novamente mais tarde.");
        limites.put(chave, anterior == null ? new Janela(agora, 1) : new Janela(anterior.inicio(), anterior.envios() + 1));
    }

    private record Challenge(String email, String hash, long issued, int attempts) {}

    public EmailVerificationService(ObjectMapper mapper, PasswordEncoder encoder, UsuarioRepository usuarios,
            @Value("${RESEND_API_KEY:}") String apiKey,
            @Value("${FILALIVRE_EMAIL_FROM:}") String from) {
        this.mapper = mapper; this.encoder = encoder; this.usuarios = usuarios;
        this.apiKey = apiKey; this.from = from;
    }

    public void iniciar(CadastroRequest req, HttpSession session) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (!req.perfil().equalsIgnoreCase("OPERADOR") && !req.perfil().equalsIgnoreCase("SUPERVISOR"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Escolha Operador ou Supervisor");
        if (usuarios.existsByEmailIgnoreCase(email))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail já cadastrado");
        synchronized (session) {
            long now = System.currentTimeMillis();
            Challenge anterior = (Challenge) session.getAttribute(KEY);
            if (anterior != null && now - anterior.issued() < 60000)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Aguarde 60 segundos antes de solicitar outro código.");
            if (apiKey.isBlank() || from.isBlank())
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Envio de e-mail ainda não configurado.");
            limitar("email:" + email, now, 5);
            limitar("global", now, 100);
            String code = String.format(Locale.ROOT, "%06d", random.nextInt(1000000));
            session.setAttribute(KEY, new Challenge(email, encoder.encode(code), now, 0));
            try {
                String body = mapper.writeValueAsString(Map.of("from", from, "to", new String[]{email},
                        "subject", "FilaLivre — Código de verificação",
                        "text", "Seu código de verificação é: " + code + ". Válido por 5 minutos. Não compartilhe este código."));
                var request = HttpRequest.newBuilder(URI.create("https://api.resend.com/emails"))
                        .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + apiKey)
                        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
                var response = client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() < 200 || response.statusCode() >= 300)
                    throw new java.io.IOException("Falha no provedor");
            } catch (java.io.IOException ex) {
                session.removeAttribute(KEY);
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Não foi possível enviar o código. Tente novamente.");
            } catch (InterruptedException ex) {
                session.removeAttribute(KEY);
                Thread.currentThread().interrupt();
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Envio interrompido. Tente novamente.");
            }
        }
    }

    public void confirmar(CadastroRequest req, String codigo, HttpSession session) {
        synchronized (session) {
            Challenge c = (Challenge) session.getAttribute(KEY);
            if (c == null || !c.email().equals(req.email().trim().toLowerCase(Locale.ROOT))
                    || System.currentTimeMillis() - c.issued() >= 300000 || c.attempts() >= 5)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Código expirado ou bloqueado. Solicite outro.");
            if (codigo == null || !codigo.matches("[0-9]{6}") || !encoder.matches(codigo, c.hash())) {
                session.setAttribute(KEY, new Challenge(c.email(), c.hash(), c.issued(), c.attempts() + 1));
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Código incorreto.");
            }
            session.removeAttribute(KEY);
        }
    }
}
