package com.logistics.logistics.tenant.infrastructure.web;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.logistics.logistics.shared.application.PageResult;
import com.logistics.logistics.shared.domain.InvalidFieldException;
import com.logistics.logistics.shared.security.SecurityConfig;
import com.logistics.logistics.support.TestTenants;
import com.logistics.logistics.support.WithTenantUser;
import com.logistics.logistics.tenant.application.CarrierNotFoundException;
import com.logistics.logistics.tenant.application.CarrierService;
import com.logistics.logistics.tenant.application.DuplicateCnpjException;
import com.logistics.logistics.tenant.domain.Carrier;
import com.logistics.logistics.tenant.domain.CarrierStatus;
import com.logistics.logistics.tenant.domain.CarrierStatusUnchangedException;
import com.logistics.logistics.tenant.domain.Cnpj;

/** Rotas de transportadoras (spec 005). O PLATFORM_ADMIN não tem transportadora, e nem precisa (TEN-011). */
@WebMvcTest(CarrierController.class)
@Import({SecurityConfig.class, TestTenants.ActiveDirectory.class})
@WithTenantUser(username = "plataforma.dev", roles = "PLATFORM_ADMIN", tenantId = "")
class CarrierControllerTest {

  private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 6, 10, 0, 0, 0, ZoneOffset.UTC);
  private static final Carrier CARRIER = Carrier.create("Rápido Sul Ltda", Cnpj.parse("11222333000181"), NOW);

  @Autowired MockMvc mvc;
  @MockBean CarrierService carriers;

  // @req TEN-001
  @Test
  void createsCarrierWithLocationAndDigitsOnlyCnpj() throws Exception {
    when(carriers.create("Rápido Sul Ltda", "11.222.333/0001-81")).thenReturn(CARRIER);

    mvc.perform(post("/api/v1/carriers").contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\": \"Rápido Sul Ltda\", \"cnpj\": \"11.222.333/0001-81\"}"))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "http://localhost/api/v1/carriers/" + CARRIER.id()))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.cnpj").value("11222333000181"));
  }

  // @req TEN-001
  @Test
  void cnpjIsOptional() throws Exception {
    Carrier withoutCnpj = Carrier.create("Sem CNPJ", null, NOW);
    when(carriers.create(eq("Sem CNPJ"), isNull())).thenReturn(withoutCnpj);

    mvc.perform(post("/api/v1/carriers").contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Sem CNPJ\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.cnpj").doesNotExist());
  }

  // @req TEN-002
  @Test
  void invalidNameOrCnpjIs400WithFieldErrors() throws Exception {
    for (String body : List.of("{}", "{\"name\": \"\"}", "{\"name\": \" Rápido\"}", "{\"name\": \"" + "x".repeat(121) + "\"}"))
      mvc.perform(post("/api/v1/carriers").contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors.name").exists());
    mvc.perform(post("/api/v1/carriers").contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\": \"Rápido\", \"cnpj\": \"11-222\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.cnpj").exists());
    verify(carriers, never()).create(any(), any());

    // Dígito verificador errado: recusado pelo domínio, no mesmo formato
    when(carriers.create("Rápido", "11222333000182")).thenThrow(new InvalidFieldException("cnpj", "CNPJ inválido"));
    mvc.perform(post("/api/v1/carriers").contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\": \"Rápido\", \"cnpj\": \"11222333000182\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.cnpj").value("CNPJ inválido"))
        .andExpect(content().string(not(containsString("11222333000182"))));
  }

  // @req TEN-002
  @Test
  void duplicateCnpjIs409() throws Exception {
    when(carriers.create("Outra", "11222333000181")).thenThrow(new DuplicateCnpjException());

    mvc.perform(post("/api/v1/carriers").contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\": \"Outra\", \"cnpj\": \"11222333000181\"}"))
        .andExpect(status().isConflict())
        .andExpect(content().string(not(containsString("11222333000181"))));
  }

  // @req TEN-003
  @Test
  void listsWithDefaultsAndFiltersAndDetails() throws Exception {
    when(carriers.list(null, 0, 20)).thenReturn(new PageResult<>(List.of(CARRIER), 0, 20, 1, 1));
    when(carriers.list(CarrierStatus.INACTIVE, 1, 100)).thenReturn(new PageResult<>(List.of(), 1, 100, 0, 0));
    when(carriers.get(CARRIER.id())).thenReturn(CARRIER);
    UUID unknown = UUID.randomUUID();
    when(carriers.get(unknown)).thenThrow(new CarrierNotFoundException(unknown));

    mvc.perform(get("/api/v1/carriers"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].name").value("Rápido Sul Ltda"))
        .andExpect(jsonPath("$.totalItems").value(1));
    mvc.perform(get("/api/v1/carriers").param("status", "INACTIVE").param("page", "1").param("size", "100"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/carriers").param("size", "101")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/carriers/{id}", CARRIER.id())).andExpect(jsonPath("$.id").value(CARRIER.id().toString()));
    mvc.perform(get("/api/v1/carriers/{id}", unknown)).andExpect(status().isNotFound());
  }

  // @req TEN-004
  @Test
  void changesStatusAndRefusesTheCurrentOne() throws Exception {
    when(carriers.changeStatus(CARRIER.id(), CarrierStatus.INACTIVE))
        .thenReturn(CARRIER.changeStatus(CarrierStatus.INACTIVE, NOW.plusMinutes(1)));
    when(carriers.changeStatus(CARRIER.id(), CarrierStatus.ACTIVE))
        .thenThrow(new CarrierStatusUnchangedException(CarrierStatus.ACTIVE));

    mvc.perform(patch("/api/v1/carriers/{id}/status", CARRIER.id()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"INACTIVE\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("INACTIVE"));
    mvc.perform(patch("/api/v1/carriers/{id}/status", CARRIER.id()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"ACTIVE\"}"))
        .andExpect(status().isConflict());
    mvc.perform(patch("/api/v1/carriers/{id}/status", CARRIER.id()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"APAGADA\"}"))
        .andExpect(status().isBadRequest());
  }
}
