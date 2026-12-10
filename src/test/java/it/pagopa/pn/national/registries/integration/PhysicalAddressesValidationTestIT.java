package it.pagopa.pn.national.registries.integration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;

import static org.mockito.Mockito.verifyNoInteractions;

/**
 * La lista addresses di PhysicalAddressesRequestBody non deve accettare elementi null.
 */
@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
class PhysicalAddressesValidationTestIT extends AbstractNationalRegistriesComponentIT {

    @ParameterizedTest
    @ValueSource(strings = {
            "[null]",
            "[null, null]",
            "[{\"taxId\":\"PLTPLT80A01H501C\",\"recIndex\":0,\"recipientType\":\"PF\"}, null]",
            "[{\"taxId\":\"PLTPLT80A01H501C\",\"recIndex\":0,\"recipientType\":\"PF\"}, null, {\"taxId\":\"75120855137\",\"recIndex\":1,\"recipientType\":\"PG\"}]",
            "[null, {\"taxId\":\"PLTPLT80A01H501C\",\"recIndex\":0,\"recipientType\":\"PF\"}]"
    })
    void physicalAddresses_nullElementsInAddresses_returnsBadRequest(String addresses) {
        String body = "{\"correlationId\":\"corr-null-addresses\",\"referenceRequestDate\":\"2026-10-10T10:15:30Z\",\"addresses\":" + addresses + "}";

        webTestClient.post()
                .uri("/national-registries-private/physical-addresses")
                .header("pn-national-registries-cx-id", CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest();

        verifyNoInteractions(inadClient, infoCamereClient, anprClient);
    }
}
