package it.pagopa.pn.national.registries.integration.physical;

import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.integration.AbstractNationalRegistriesComponentIT;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * POST /national-registries-private/registro-imprese/address: endpoint puntuale Registro Imprese (sede legale).
 * Il client InfoCamere è mockato.
 */
class RegistroImpreseAddressTestIT extends AbstractNationalRegistriesComponentIT {

    private WebTestClient.ResponseSpec postAddress(String taxId) {
        return webTestClient.post()
                .uri("/national-registries-private/registro-imprese/address")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"filter":{"taxId":"%s","correlationId":"%s"}}
                        """.formatted(taxId, newCorrelationId("ri")))
                .exchange();
    }

    private WebTestClient.BodyContentSpec getAddress(AddressRegistroImprese response) {
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA)).thenReturn(Mono.just(response));
        return postAddress(VALID_PG_PIVA).expectStatus().isOk().expectBody();
    }

    @Test
    void Found_ReturnsProfessionalAddress() {
        getAddress(registroImpreseAddress(VALID_PG_PIVA, "VIA", "Milano", "25", "Milano", "MI", "20100"))
                .jsonPath("$.taxId").isEqualTo(VALID_PG_PIVA)
                .jsonPath("$.professionalAddress.address").isEqualTo("VIA Milano 25")
                .jsonPath("$.professionalAddress.municipality").isEqualTo("Milano")
                .jsonPath("$.professionalAddress.province").isEqualTo("MI")
                .jsonPath("$.professionalAddress.zip").isEqualTo("20100")
                .jsonPath("$.professionalAddress.stato").isEqualTo("IT");
    }

    @Test
    void ForeignAddress_ReturnsForeignState() {
        getAddress(registroImpreseAddress(VALID_PG_PIVA, "AVENUE", "EUROPA", "5", "Bruxelles", "BE", "1000", "BE"))
                .jsonPath("$.professionalAddress.address").isEqualTo("AVENUE EUROPA 5")
                .jsonPath("$.professionalAddress.stato").isEqualTo("BE");
    }

    @Test
    void UkAddress_KeepsPostcodeAsReceived() {
        getAddress(registroImpreseAddress(VALID_PG_PIVA, "STREET", "BAKER", "221", "London", "LN", "SW1A1AA", "UK"))
                .jsonPath("$.professionalAddress.zip").isEqualTo("SW1A1AA")
                .jsonPath("$.professionalAddress.stato").isEqualTo("UK");
    }

    @Test
    void AddressWithApostrophes_IsReturnedUnchanged() {
        getAddress(registroImpreseAddress(VALID_PG_PIVA, "VIA", "SANT'AGATA D'ESARO", "15", "Milano", "MI", "20100"))
                .jsonPath("$.professionalAddress.address").isEqualTo("VIA SANT'AGATA D'ESARO 15");
    }

    @Test
    void InfoCamereErrorResponse_DoesNotFailAndReturnsNoAddress() {
        AddressRegistroImprese notFound = new AddressRegistroImprese();
        notFound.setCf(VALID_PG_PIVA);
        notFound.setCode("ERR_00");
        notFound.setDescription("Sede not found");

        getAddress(notFound)
                .jsonPath("$.professionalAddress.address").doesNotExist();
    }

    @Test
    void WithoutLegalAddress_ReturnsNoAddress() {
        AddressRegistroImprese withoutAddress = new AddressRegistroImprese();
        withoutAddress.setCf(VALID_PG_PIVA);

        getAddress(withoutAddress)
                .jsonPath("$.professionalAddress.address").doesNotExist();
    }

    @Test
    void TechnicalError_ReturnsServerError() {
        when(infoCamereClient.getLegalAddress(VALID_PG_PIVA)).thenReturn(Mono.error(new RuntimeException("Registro Imprese unavailable")));

        postAddress(VALID_PG_PIVA).expectStatus().is5xxServerError();
    }

    @Test
    void InvalidTaxId_ReturnsBadRequestWithoutCallingInfoCamere() {
        postAddress("INVALID").expectStatus().isBadRequest();

        verifyNoInteractions(infoCamereClient);
    }
}
