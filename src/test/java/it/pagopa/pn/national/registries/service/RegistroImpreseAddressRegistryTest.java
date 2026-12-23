
package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.infocamere.InfoCamereClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.converter.GatewayConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.stream.Stream;

import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.ERROR;
import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.WORKED;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.INIPEC;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.REGISTRO_IMPRESE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RegistroImpreseAddressRegistryTest {

    private static final String TAX_ID = "12345678901";
    private static final String CORRELATION_ID = "correlation-id";
    private static final String CLIENT_ID = "client-id";

    @Mock
    private InfoCamereClient infoCamereClient;
    @Mock
    private NationalRegistriesRequestsRepository repository;
    @Mock
    private NationalRegistriesConfig config;
    @Mock
    private GatewayUtils gatewayUtils;

    private RegistroImpreseAddressRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new RegistroImpreseAddressRegistry(infoCamereClient, repository, config, gatewayUtils);
    }

    private NationalRegistriesRequest entity(GatewayDownstreamService nextRegistry) {
        NationalRegistriesRequest entity = new NationalRegistriesRequest();
        entity.setClientId(CLIENT_ID);
        entity.setNextRegistry(nextRegistry);
        return entity;
    }

    private PnAddressGatewayEvent.Payload payload() {
        return PnAddressGatewayEvent.Payload.builder()
                .taxId(TAX_ID)
                .correlationId(CORRELATION_ID)
                .pnNationalRegistriesCxId(CLIENT_ID)
                .recipientType("PG")
                .domicileType("PHYSICAL")
                .build();
    }


    private CodeSqsDto sqsDto(boolean hasAddress) {
        return mock(CodeSqsDto.class, invocation -> {
            if ("getPhysicalAddress".equals(invocation.getMethod().getName())) {
                return hasAddress ? mock(invocation.getMethod().getReturnType()) : null;
            }
            return Answers.RETURNS_DEFAULTS.answer(invocation);
        });
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> addressScenarios() {
        return Stream.of(
                org.junit.jupiter.params.provider.Arguments.of(true, null, true),
                org.junit.jupiter.params.provider.Arguments.of(true, INIPEC, true),
                org.junit.jupiter.params.provider.Arguments.of(false, null, true),
                org.junit.jupiter.params.provider.Arguments.of(false, INIPEC, false)
        );
    }

    @ParameterizedTest
    @MethodSource("addressScenarios")
    void setsResultPayloadAccordingToAddressAndNextRegistry(boolean hasAddress, GatewayDownstreamService nextRegistry, boolean expectedPayload) {

        var response = new AddressRegistroImprese();
        var entity = entity(nextRegistry);
        var codeSqsDto = sqsDto(hasAddress);

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.just(response));
        when(gatewayUtils.convertToString(response)).thenReturn("original-response");

        if (expectedPayload) {
            when(gatewayUtils.convertGatewayResponseToString(
                    any(GatewayResponse.class)))
                    .thenReturn("serialized-payload");
        }

        try (MockedStatic<GatewayConverter> converter = mockStatic(GatewayConverter.class)) {

            converter.when(() -> GatewayConverter.regImpToSqsDto(CORRELATION_ID, response)).thenReturn(codeSqsDto);

            StepVerifier.create(registry.retrieveAddress(TAX_ID, CORRELATION_ID, entity))
                    .assertNext(result -> {
                        assertSame(entity, result);
                        assertEquals("original-response", result.getOriginalResponse());
                        if (expectedPayload) {
                            assertEquals("serialized-payload", result.getResultPayload());
                        } else {
                            assertNull(result.getResultPayload());
                        }
                    })
                    .verifyComplete();
        }

        if (expectedPayload) {
            verify(gatewayUtils).convertGatewayResponseToString(
                    any(GatewayResponse.class));
        } else {
            verify(gatewayUtils, never()).convertGatewayResponseToString(
                    any(GatewayResponse.class));
        }
    }

    @Test
    void persistsErrorWhenInfoCamereReturnsBadRequest() {
        when(config.getBatchRequestTtl()).thenReturn(3600);

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.error(
                        WebClientResponseException.create(400, "Bad Request", null, null, null)));

        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(registry.submit(payload(), null)).verifyComplete();

        verify(repository).putRequest(argThat(entity ->
                entity.getStatus() == ERROR
                        && entity.getResultPayload() == null
                        && entity.getRegistry() == REGISTRO_IMPRESE
        ));
    }

    @Test
    void propagatesServerErrorWithoutPersisting() {
        when(config.getBatchRequestTtl()).thenReturn(3600);

        var failure = WebClientResponseException.create(500, "Internal Server Error", null, null, null);

        when(infoCamereClient.getLegalAddress(TAX_ID))
                .thenReturn(Mono.error(failure));

        StepVerifier.create(registry.submit(payload(), null))
                .expectErrorSatisfies(error -> assertSame(failure, error))
                .verify();

        verifyNoInteractions(repository);
    }

    @Test
    void persistsWorkedWithoutPayloadWhenClientReturnsMonoEmpty() {
        when(config.getBatchRequestTtl()).thenReturn(3600);

        when(infoCamereClient.getLegalAddress(TAX_ID)).thenReturn(Mono.empty());
        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(registry.submit(payload(), null))
                .verifyComplete();

        verify(repository).putRequest(argThat(entity ->
                entity.getStatus() == WORKED
                        && entity.getResultPayload() == null
        ));
    }
}
