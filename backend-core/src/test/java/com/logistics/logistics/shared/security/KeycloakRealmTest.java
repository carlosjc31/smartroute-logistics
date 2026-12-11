package com.logistics.logistics.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Lê o realm de desenvolvimento ({@code infra/keycloak}) e confere a configuração de que a spec 005 depende. */
class KeycloakRealmTest {

  private static final Path REALM = Path.of("..", "infra", "keycloak", "smartroute-realm.json");
  private static final String INITIAL_CARRIER = "00000000-0000-4000-8000-000000000001";
  private static final ObjectMapper JSON = new ObjectMapper();

  private static JsonNode realm;
  private static JsonNode userProfile;

  @BeforeAll
  static void load() throws IOException {
    realm = JSON.readTree(REALM.toFile());
    JsonNode providers = realm.path("components").path("org.keycloak.userprofile.UserProfileProvider");
    assertThat(providers.size()).as("um provedor de User Profile").isEqualTo(1);
    userProfile = JSON.readTree(providers.get(0).path("config").path("kc.user.profile.config").get(0).asText());
  }

  // @req TEN-018
  @Test
  void onlyAdminsCanEditTheCarrierAttribute() {
    JsonNode tenantId = attribute("tenant_id");
    assertThat(texts(tenantId.path("permissions").path("edit"))).containsExactly("admin");
    assertThat(texts(tenantId.path("permissions").path("view"))).containsExactlyInAnyOrder("admin", "user");
    // ENABLED deixaria o usuário criar atributos não declarados pelo console de conta
    assertThat(userProfile.path("unmanagedAttributePolicy").asText("")).isNotEqualTo("ENABLED");
  }

  // @req TEN-010, TEN-018
  @Test
  void carrierAttributeGoesToTheAccessToken() {
    JsonNode mapper = mappers().stream()
        .filter(m -> m.path("protocolMapper").asText().equals("oidc-usermodel-attribute-mapper"))
        .filter(m -> m.path("config").path("user.attribute").asText().equals("tenant_id"))
        .findFirst().orElseThrow();
    assertThat(mapper.path("config").path("claim.name").asText()).isEqualTo("tenant_id");
    assertThat(mapper.path("config").path("access.token.claim").asText()).isEqualTo("true");
    assertThat(mapper.path("config").path("multivalued").asText("false")).isEqualTo("false");
  }

  // @req TEN-020
  @Test
  void devUsersCoverEachCarrierSituation() {
    assertThat(texts(realm.path("roles").path("realm"), "name")).contains(Roles.PLATFORM_ADMIN);
    assertThat(tenantOf("admin.dev")).isEqualTo(INITIAL_CARRIER);
    assertThat(tenantOf("despacho.dev")).isEqualTo(INITIAL_CARRIER);
    assertThat(tenantOf("plataforma.dev")).isNull();
    assertThat(texts(user("plataforma.dev").path("realmRoles"))).containsExactly(Roles.PLATFORM_ADMIN);
    assertThat(tenantOf("semvinculo.dev")).isNull();
    assertThat(texts(user("semvinculo.dev").path("realmRoles"))).containsExactly(Roles.DISPATCHER);
    // Nenhuma senha fixa no arquivo: todas vêm da variável de desenvolvimento
    realm.path("users").forEach(u -> u.path("credentials")
        .forEach(c -> assertThat(c.path("value").asText()).isEqualTo("${KEYCLOAK_DEV_USERS_PASSWORD}")));
  }

  private static JsonNode attribute(String name) {
    for (JsonNode a : userProfile.path("attributes"))
      if (a.path("name").asText().equals(name)) return a;
    throw new AssertionError("atributo ausente no User Profile: " + name);
  }

  private static List<JsonNode> mappers() {
    List<JsonNode> all = new ArrayList<>();
    realm.path("clients").forEach(c -> {
      if (c.path("clientId").asText().equals("smartroute-frontend")) c.path("protocolMappers").forEach(all::add);
    });
    return all;
  }

  private static JsonNode user(String username) {
    for (JsonNode u : realm.path("users"))
      if (u.path("username").asText().equals(username)) return u;
    throw new AssertionError("usuário ausente: " + username);
  }

  private static String tenantOf(String username) {
    JsonNode values = user(username).path("attributes").path("tenant_id");
    return values.isMissingNode() ? null : values.get(0).asText();
  }

  private static List<String> texts(JsonNode array) {
    List<String> out = new ArrayList<>();
    array.forEach(n -> out.add(n.asText()));
    return out;
  }

  private static List<String> texts(JsonNode array, String field) {
    List<String> out = new ArrayList<>();
    array.forEach(n -> out.add(n.path(field).asText()));
    return out;
  }
}
