package it.pagopa.pn.national.registries.service;
import it.pagopa.pn.national.registries.client.inad.InadClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.ElementDigitalAddress;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.ResponseRequestDigitalAddress;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.Charset;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static it.pagopa.pn.national.registries.constant.DigitalAddressRecipientType.PERSONALE;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.INAD;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.INIPEC;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InadAddressRegistryTest {

    private static final String TAX_ID = "RSSMRA80A01H501U";
    private static final String CORRELATION_ID = "correlation-id";
    private static final String RESULT_PAYLOAD = "{\"result\":\"INAD\"}";
    private static final String ORIGINAL_RESPONSE = "{\"original\":\"INAD\"}";

    @Mock
    private NationalRegistriesConfig config;
    @Mock
    private NationalRegistriesRequestsRepository requestsRepository;
    @Mock
    private InadClient inadClient;
    @Mock
    private GatewayUtils gatewayUtils;

    private InadAddressRegistry registry;
    private PnAddressGatewayEvent.Payload payload;

    @BeforeEach
    void setUp() {
        registry = new InadAddressRegistry(requestsRepository, inadClient, gatewayUtils, config);

        payload = PnAddressGatewayEvent.Payload.builder()
                .correlationId(CORRELATION_ID)
                .taxId(TAX_ID)
                .recipientType("PF")
                .domicileType("DIGITAL")
                .referenceRequestDate(new Date(0))
                .pnNationalRegistriesCxId("client-id")
                .registry(null)
                .build();
    }

    @Test
    void shouldExposeRegistryAndAddressType() {
        assertEquals(INAD, registry.registry());
        assertEquals(DomicileType.DIGITAL, registry.addressType());
    }

    @Test
    void submitShouldPersistNotWorkedRequestWhenMassiveApiIsEnabled() {
        when(config.isEnableInadMassiveApi()).thenReturn(true);
        stubPersistence();

        StepVerifier.create(registry.submit(payload, INIPEC))
                .verifyComplete();

        NationalRegistriesRequest request = capturePersistedRequest();
        assertEquals(RequestStatusEnum.NOT_WORKED, request.getStatus());
        assertEquals("INAD#NOT_WORKED", request.getRegistryStatus());
        assertEquals(INIPEC, request.getNextRegistry());
        assertNull(request.getResultPayload());
        assertNull(request.getOriginalResponse());
        verifyNoInteractions(inadClient, gatewayUtils);
    }

    @Test
    void shouldPropagateUnexpectedClientErrorWithoutPersisting() {
        RuntimeException exception = new RuntimeException("INAD unavailable");
        when(inadClient.callEService(TAX_ID, CORRELATION_ID))
                .thenReturn(Mono.error(exception));

        StepVerifier.create(registry.retrieveDigitalAddressFromInadSync(payload, null))
                .expectErrorMatches(error -> error == exception)
                .verify();

        verify(gatewayUtils).logEServiceError(
                exception, "can not retrieve digital address from INAD: {}");
        verifyNoInteractions(requestsRepository);
    }

    @Test
    void shouldPropagatePersistenceError() {
        RuntimeException exception = new RuntimeException("Persistence failed");
        when(config.isEnableInadMassiveApi()).thenReturn(true);
        when(requestsRepository.putRequest(any())).thenReturn(Mono.error(exception));

        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(error -> error == exception)
                .verify();

        verify(requestsRepository).putRequest(any());
        verifyNoInteractions(inadClient);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = GatewayDownstreamService.class, names = "INIPEC")
    void submitShouldRetrieveAddressSynchronouslyWhenMassiveApiIsDisabled(
            GatewayDownstreamService nextRegistry) {
        ElementDigitalAddress address = new ElementDigitalAddress();
        address.setDigitalAddress("personal@pec.it");

        ResponseRequestDigitalAddress response = response(List.of(address));
        when(inadClient.callEService(TAX_ID, CORRELATION_ID))
                .thenReturn(Mono.just(response));
        when(gatewayUtils.convertToString(response)).thenReturn(ORIGINAL_RESPONSE);
        when(gatewayUtils.convertGatewayResponseToString(any())).thenReturn(RESULT_PAYLOAD);
        when(config.isEnablePfPecFallbackFlow()).thenReturn(true);
        stubPersistence();

        when(config.getBatchRequestTtl()).thenReturn(3600);
        long before = Instant.now().getEpochSecond();

        StepVerifier.create(registry.submit(payload, nextRegistry))
                .verifyComplete();

        NationalRegistriesRequest request = capturePersistedRequest();
        assertEquals(RequestStatusEnum.WORKED, request.getStatus());
        assertEquals("INAD#WORKED", request.getRegistryStatus());
        assertEquals(ORIGINAL_RESPONSE, request.getOriginalResponse());
        assertEquals(RESULT_PAYLOAD, request.getResultPayload());
        assertEquals(nextRegistry, request.getNextRegistry());

        ArgumentCaptor<GatewayResponse> captor =
                ArgumentCaptor.forClass(GatewayResponse.class);
        verify(gatewayUtils).convertGatewayResponseToString(captor.capture());

        assertEquals("client-id", captor.getValue().getClientId());
        CodeSqsDto result = captor.getValue().getPayload();
        assertEquals(CORRELATION_ID, result.getCorrelationId());
        assertEquals("INAD", result.getRegistry());
        assertEquals(1, result.getDigitalAddress().size());
        assertEquals("personal@pec.it", result.getDigitalAddress().getFirst().getAddress());
        assertEquals(PERSONALE.getValue(), result.getDigitalAddress().getFirst().getRecipient());
        assertSyncTtl(request, before);

        verify(inadClient).callEService(TAX_ID, CORRELATION_ID);
        verify(gatewayUtils, never()).convertCodeSqsDtoToString(any());
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = GatewayDownstreamService.class, names = "INIPEC")
    void shouldPersistMissingAddressWithOptionalFallback(GatewayDownstreamService nextRegistry) {
        ResponseRequestDigitalAddress response = response(List.of());
        when(inadClient.callEService(TAX_ID, CORRELATION_ID))
                .thenReturn(Mono.just(response));
        when(gatewayUtils.convertToString(response)).thenReturn(ORIGINAL_RESPONSE);
        if (nextRegistry == null) {
            when(gatewayUtils.convertGatewayResponseToString(any())).thenReturn(RESULT_PAYLOAD);
        }
        stubPersistence();
        when(config.getBatchRequestTtl()).thenReturn(3600);
        long before = Instant.now().getEpochSecond();

        StepVerifier.create(registry.retrieveDigitalAddressFromInadSync(payload, nextRegistry))
                .verifyComplete();

        NationalRegistriesRequest request = capturePersistedRequest();
        assertEquals(RequestStatusEnum.WORKED, request.getStatus());
        assertEquals(nextRegistry, request.getNextRegistry());
        assertEquals(ORIGINAL_RESPONSE, request.getOriginalResponse());
        assertEmptyResultHandling(request, nextRegistry);
        assertSyncTtl(request, before);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = GatewayDownstreamService.class, names = "INIPEC")
    void shouldPersistCfNotFoundOnlyOnce(GatewayDownstreamService nextRegistry) {
        PnNationalRegistriesException exception = new PnNationalRegistriesException(
                "CF non trovato",
                HttpStatus.NOT_FOUND.value(),
                HttpStatus.NOT_FOUND.getReasonPhrase(),
                null,
                null,
                Charset.defaultCharset(),
                Object.class);

        when(inadClient.callEService(TAX_ID, CORRELATION_ID))
                .thenReturn(Mono.error(exception));
        if (nextRegistry == null) {
            when(gatewayUtils.convertGatewayResponseToString(any())).thenReturn(RESULT_PAYLOAD);
        }
        stubPersistence();
        when(config.getBatchRequestTtl()).thenReturn(3600);
        long before = Instant.now().getEpochSecond();

        StepVerifier.create(registry.retrieveDigitalAddressFromInadSync(payload, nextRegistry))
                .verifyComplete();

        NationalRegistriesRequest request = capturePersistedRequest();
        assertEquals(RequestStatusEnum.WORKED, request.getStatus());
        assertEquals(nextRegistry, request.getNextRegistry());
        assertNull(request.getOriginalResponse());
        assertEmptyResultHandling(request, nextRegistry);
        assertSyncTtl(request, before);
        verify(gatewayUtils, never()).logEServiceError(any(), any());
    }

    private ResponseRequestDigitalAddress response(List<ElementDigitalAddress> addresses) {
        ResponseRequestDigitalAddress response = new ResponseRequestDigitalAddress();
        response.setCodiceFiscale(TAX_ID);
        response.setDigitalAddress(addresses);
        return response;
    }

    private void stubPersistence() {
        when(requestsRepository.putRequest(any()))
                .thenAnswer(invocation -> Mono.just(
                        invocation.getArgument(0, NationalRegistriesRequest.class)));
    }

    private NationalRegistriesRequest capturePersistedRequest() {
        ArgumentCaptor<NationalRegistriesRequest> captor =
                ArgumentCaptor.forClass(NationalRegistriesRequest.class);
        verify(requestsRepository, times(1)).putRequest(captor.capture());

        NationalRegistriesRequest request = captor.getValue();
        assertEquals(INAD, request.getRegistry());
        assertEquals(CORRELATION_ID, request.getCorrelationId());
        assertEquals(TAX_ID, request.getTaxId());
        assertEquals("client-id", request.getClientId());
        assertEquals("PF", request.getRecipientType());
        assertEquals("DIGITAL", request.getDomicileType());
        assertEquals(payload.getReferenceRequestDate().toInstant().toString(),
                request.getReferenceRequestDate());
        return request;
    }

    private void assertEmptyResultHandling(
            NationalRegistriesRequest request, GatewayDownstreamService nextRegistry) {
        if (nextRegistry == null) {
            assertEquals(RESULT_PAYLOAD, request.getResultPayload());

            ArgumentCaptor<GatewayResponse> captor =
                    ArgumentCaptor.forClass(GatewayResponse.class);
            verify(gatewayUtils).convertGatewayResponseToString(captor.capture());

            assertEquals("client-id", captor.getValue().getClientId());
            CodeSqsDto result = captor.getValue().getPayload();
            assertEquals(CORRELATION_ID, result.getCorrelationId());
            assertEquals("INAD", result.getRegistry());
            assertTrue(result.getDigitalAddress().isEmpty());
        } else {
            assertNull(request.getResultPayload());
            verify(gatewayUtils, never()).convertGatewayResponseToString(any());
        }
        verify(gatewayUtils, never()).convertCodeSqsDtoToString(any());
    }

    private void assertSyncTtl(NationalRegistriesRequest request, long before) {
        assertNotNull(request.getTtl());
        assertTrue(request.getTtl() >= before + 3600);
        assertTrue(request.getTtl() <= Instant.now().getEpochSecond() + 3600);
    }

}