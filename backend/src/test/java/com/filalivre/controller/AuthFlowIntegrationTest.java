package com.filalivre.controller;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.filalivre.dto.CadastroRequest;
import com.filalivre.dto.LoginRequest;
import com.filalivre.model.Perfil;
import com.filalivre.model.Usuario;
import com.filalivre.repository.CaixaRepository;
import com.filalivre.repository.MercadoRepository;
import com.filalivre.repository.UsuarioRepository;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "filalivre.dados-iniciais.demo=true")
@AutoConfigureMockMvc
class AuthFlowIntegrationTest {

    private static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:18");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private MercadoRepository mercadoRepository;

    @Autowired
    private CaixaRepository caixaRepository;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.filalivre.service.EmailVerificacao emailVerificacao;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        DATABASE.start();
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }

    @Test
    void cadastroCriaContaPersistenteEPermiteLogin() throws Exception {
        String email = "novo-" + UUID.randomUUID() + "@example.invalid";
        String senha = "SenhaSegura123!";
        CadastroRequest cadastro = new CadastroRequest("Novo Operador", email, senha, "operador");

        MockHttpSession pendente = new MockHttpSession();
        mockMvc.perform(post("/api/auth/cadastro").session(pendente)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cadastro)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario").doesNotExist());
        org.junit.jupiter.api.Assertions.assertFalse(usuarioRepository.existsByEmailIgnoreCase(email));
        var codigo = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(emailVerificacao).enviar(org.mockito.ArgumentMatchers.eq(email),
                codigo.capture(), org.mockito.ArgumentMatchers.any());
        mockMvc.perform(post("/api/auth/verificar-email").session(pendente).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"errado\"}"))
                .andExpect(status().isBadRequest());
        String confirmacao = objectMapper.writeValueAsString(Map.of("codigo", codigo.getValue()));
        mockMvc.perform(post("/api/auth/verificar-email").session(pendente).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(confirmacao))
                .andExpect(status().isOk()).andExpect(jsonPath("$.usuario.email").value(email));
        mockMvc.perform(post("/api/auth/verificar-email").session(pendente).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(confirmacao))
                .andExpect(status().isBadRequest());

        Usuario salvo = usuarioRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertTrue(passwordEncoder.matches(senha, salvo.getSenha()));
        MockHttpSession sessao = login(email, senha);
        assertNotNull(sessao);

        mockMvc.perform(get("/api/auth/eu").session(sessao))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void contasDemonstrativasPodemAutenticarEEstaoAssociadasAoMercado() throws Exception {
        Map<String, String> contas = Map.of(
                "admin@filalivre.com", "admin123",
                "supervisor@filalivre.com", "supervisor123",
                "operador@filalivre.com", "operador123");

        for (Map.Entry<String, String> conta : contas.entrySet()) {
            mockMvc.perform(post("/api/auth/login")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new LoginRequest(conta.getKey(), conta.getValue()))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value(conta.getKey()));
        }

        Usuario supervisor = usuarioRepository.findByEmailIgnoreCase("supervisor@filalivre.com").orElseThrow();
        Usuario operador = usuarioRepository.findByEmailIgnoreCase("operador@filalivre.com").orElseThrow();
        var mercado = mercadoRepository.findByCodigoAcessoIgnoreCase("MERCADO1").orElseThrow();
        assertTrue(supervisor.isEnabled());
        assertTrue(operador.isEnabled());
        assertTrue(supervisor.pertenceAoMercado(mercado));
        assertTrue(operador.pertenceAoMercado(mercado));
        org.junit.jupiter.api.Assertions.assertEquals(Perfil.SUPERVISOR, supervisor.getPerfil());
        org.junit.jupiter.api.Assertions.assertEquals(Perfil.OPERADOR, operador.getPerfil());
        org.junit.jupiter.api.Assertions.assertEquals(1, caixaRepository.findAllByMercadoIdAndAtivoTrueOrderByNumeroAsc(mercado.getId()).size());
    }

    @Test
    void cadastroRejeitaPerfilPrivilegiadoEEmailDuplicado() throws Exception {
        String email = "operador@filalivre.com";
        CadastroRequest cadastro = new CadastroRequest("Operador", email, "SenhaSegura123!", "OPERADOR");

        mockMvc.perform(post("/api/auth/cadastro")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cadastro)))
                .andExpect(status().isConflict());

        CadastroRequest cadastroAdmin = new CadastroRequest(
                "Administrador indevido", "admin-" + email, "SenhaSegura123!", "ADMINISTRADOR");
        mockMvc.perform(post("/api/auth/cadastro")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cadastroAdmin)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void entradaPorCodigoApareceNoPainelEPermiteGerarRelatorio() throws Exception {
        MockHttpSession operador = login("operador@filalivre.com", "operador123");
        MockHttpSession supervisor = login("supervisor@filalivre.com", "supervisor123");
        for (String dados : java.util.List.of(
                "{\"codigo\":\"MERCADO1\"}",
                "{\"codigo\":\"MERCADO1\",\"anydeskId\":\"123 456 789\"}",
                "{\"codigo\":\"MERCADO1\",\"anydeskId\":\"\"}")) {
            mockMvc.perform(post("/api/mercados/entrar").session(operador).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(dados))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/caixas").session(supervisor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.operadorNome == 'Operador Demonstração')].anydeskId").value(org.hamcrest.Matchers.contains("123456789")))
                .andExpect(jsonPath("$[?(@.operadorNome == 'Operador Demonstração')]").value(org.hamcrest.Matchers.hasSize(1)));
        mockMvc.perform(post("/api/caixas").session(supervisor).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"localizacao\":\"Entrada\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/relatorios/solicitacoes").session(supervisor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.porDia").isArray());
    }

    private MockHttpSession login(String email, String senha) throws Exception {
        return (MockHttpSession) mockMvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, senha))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
}
