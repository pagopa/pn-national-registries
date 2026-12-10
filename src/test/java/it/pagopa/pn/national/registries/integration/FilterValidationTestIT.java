package it.pagopa.pn.national.registries.integration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
class FilterValidationTestIT extends AbstractNationalRegistriesComponentIT {

    @ParameterizedTest(name = "body: {0}")
    @ValueSource(strings = {"{}", "{\"filter\":null}", "{\"filter\":{}}"})
    void missingNullOrEmptyFilter_returnsBadRequest(String body) {
        assertAll(Stream.of(
                "/inipec/digital-address",
                "/PF/inad/digital-address",
                "/registro-imprese/address",
                "/anpr/address",
                "/agenzia-entrate/legal",
                "/ipa/pec",
                "/agenzia-entrate/tax-id",
                "/infocamere/legal",
                "/PF/addresses",
                "/infocamere/legal-institutions"
        ).map(endpoint -> () -> assertBadRequest(endpoint, body)));
    }

    private void assertBadRequest(String endpoint, String body) {
        webTestClient.post()
                .uri("/national-registries-private" + endpoint)
                .header("pn-national-registries-cx-id", CX_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().value(status -> assertEquals(HttpStatus.BAD_REQUEST.value(), status,
                        () -> "Unexpected HTTP " + status + " for " + endpoint + " with body " + body));
    }
}
