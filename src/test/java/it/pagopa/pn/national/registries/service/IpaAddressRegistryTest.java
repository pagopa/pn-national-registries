package it.pagopa.pn.national.registries.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.pagopa.pn.national.registries.client.ipa.IpaClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.config.PnNationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.IpaConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.DataWS05Dto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.DataWS23Dto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.ResultDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS05ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS23ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.IPAPecErrorDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.model.ipa.IpaSecret;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.INIPEC;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.IPA;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IpaAddressRegistryTest {

    private static final Instant REFERENCE_DATE = Instant.parse("2026-04-15T10:00:00Z");
    private static final int TTL_SECONDS = 3600;
    private static final String AUTH_ID = "test-auth-id";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PnAddressGatewayEvent.Payload payload = PnAddressGatewayEvent.Payload.builder()
            .taxId("12345678901")
            .correlationId("correlation-id")
            .recipientType("PG")
            .domicileType("DIGITAL")
            .referenceRequestDate(Date.from(REFERENCE_DATE))
            .pnNationalRegistriesCxId("client-id")
            .build();

    @Mock
    private IpaClient ipaClient;
    @Mock
    private PnNationalRegistriesSecretService secretService;
    @Mock
    private NationalRegistriesRequestsRepository repository;
    @Mock
    private NationalRegistriesConfig config;

    private IpaAddressRegistry registry;

    @BeforeEach
    void setUp() {
        new PnNationalRegistriesConfig().postProcessAfterInitialization(objectMapper, "objectMapper");
        var ipaConfig = new NationalRegistriesConfig.Ipa();
        ipaConfig.setSecret("ipa-test-secret");
        var secret = new IpaSecret();
        secret.setAuthId(AUTH_ID);
        when(config.getIpa()).thenReturn(ipaConfig);
        when(config.getBatchRequestTtl()).thenReturn(TTL_SECONDS);
        when(secretService.getIpaSecret(ipaConfig.getSecret())).thenReturn(secret);
        registry = new IpaAddressRegistry(ipaClient, new IpaConverter(), secretService,
                new GatewayUtils(objectMapper), repository, config);
    }

    @Test
    void persistsWorkedWithSerializedPositiveResponse() throws Exception {
        stubWs23(ws23Response(1, "ipa@pec.it"));

        var entity = submitAndCapture(RequestStatusEnum.WORKED, INIPEC);

        var result = objectMapper.readTree(entity.getResultPayload());
        assertEquals(payload.getPnNationalRegistriesCxId(), result.path("clientId").asText());
        var resultPayload = result.path("payload");
        assertEquals(payload.getCorrelationId(), resultPayload.path("correlationId").asText());
        assertEquals("IPA", resultPayload.path("registry").asText());
        assertEquals(1, resultPayload.path("digitalAddress").size());
        assertEquals("ipa@pec.it", resultPayload.path("digitalAddress").path(0).path("address").asText());
        verify(ipaClient).callEServiceWS23(payload.getTaxId(), AUTH_ID);
        verify(ipaClient, never()).callEServiceWS05(any(), any());
    }

    @Test
    void retrievesPecFromWs05WhenWs23ReturnsMultipleRecords() throws Exception {
        stubWs23(ws23Response(2, "ws23@pec.it"));
        when(ipaClient.callEServiceWS05("cod-amm", AUTH_ID)).thenReturn(Mono.just(
                new WS05ResponseDto().result(new ResultDto().numItems(1)).data(new DataWS05Dto().mail1("ws05@pec.it"))));

        var entity = submitAndCapture(RequestStatusEnum.WORKED, INIPEC);

        assertEquals("ws05@pec.it", objectMapper.readTree(entity.getResultPayload())
                .at("/payload/digitalAddress/0/address").asText());
        verify(ipaClient).callEServiceWS05("cod-amm", AUTH_ID);
    }

    @Test
    void persistsWorkedWithNoDigitalAddressWhenWs23ReportsZeroItems() throws Exception {
        stubWs23(new WS23ResponseDto().result(new ResultDto().numItems(0)));

        var entity = submitAndCapture(RequestStatusEnum.WORKED, INIPEC);

        assertTrue(objectMapper.readTree(entity.getResultPayload()).at("/payload/digitalAddress").isNull());
    }

    @Test
    void persistsWorkedWithNoDigitalAddressWhenWs05ReportsZeroItems() throws Exception {
        stubWs23(ws23Response(2, "ws23@pec.it"));
        when(ipaClient.callEServiceWS05("cod-amm", AUTH_ID))
                .thenReturn(Mono.just(new WS05ResponseDto().result(new ResultDto().numItems(0))));

        var entity = submitAndCapture(RequestStatusEnum.WORKED, INIPEC);

        assertTrue(objectMapper.readTree(entity.getResultPayload()).at("/payload/digitalAddress").isNull());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "not-an-email")
    void persistsWorkedWithAddressAsReturnedByIpa(String address) throws Exception {
        stubWs23(ws23Response(1, address));

        var entity = submitAndCapture(RequestStatusEnum.WORKED, INIPEC);
        var addresses = objectMapper.readTree(entity.getResultPayload()).at("/payload/digitalAddress");

        if (address == null) {
            assertTrue(addresses.isNull());
        } else {
            assertEquals(1, addresses.size());
            assertEquals(address, addresses.at("/0/address").textValue());
        }
    }

    @Test
    void completesWithoutPersistingWhenPublisherIsEmpty() {
        when(ipaClient.callEServiceWS23(payload.getTaxId(), AUTH_ID)).thenReturn(Mono.empty());

        StepVerifier.create(registry.submit(payload, INIPEC)).verifyComplete();

        verifyNoInteractions(repository);
    }

    @Test
    void persistsErrorOnBadRequest() {
        when(ipaClient.callEServiceWS23(payload.getTaxId(), AUTH_ID)).thenReturn(Mono.error(httpError(HttpStatus.BAD_REQUEST)));

        assertNull(submitAndCapture(RequestStatusEnum.ERROR, INIPEC).getResultPayload());
    }

    @Test
    void persistsErrorWhenWs23ReportsAnApplicationError() {
        stubWs23(new WS23ResponseDto().result(new ResultDto().codErr(1).descErr("WS23 application error")));

        assertNull(submitAndCapture(RequestStatusEnum.ERROR, INIPEC).getResultPayload());
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 429, 500})
    void propagatesOtherIpaHttpErrorsWithoutPersisting(int status) {
        var failure = httpError(HttpStatus.valueOf(status));
        when(ipaClient.callEServiceWS23(payload.getTaxId(), AUTH_ID)).thenReturn(Mono.error(failure));

        StepVerifier.create(registry.submit(payload, INIPEC)).expectErrorSatisfies(error -> assertSame(failure, error)).verify();

        verifyNoInteractions(repository);
    }

    @Test
    void propagatesSynchronousLookupErrorsWithoutPersisting() {
        var failure = new IllegalStateException("IPA unavailable");
        when(ipaClient.callEServiceWS23(payload.getTaxId(), AUTH_ID)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class, () -> registry.submit(payload, INIPEC)));

        verifyNoInteractions(repository);
    }

    @Test
    void propagatesPersistenceErrorWithoutTryingToWriteAnErrorRecord() {
        var failure = httpError(HttpStatus.BAD_REQUEST);
        stubWs23(new WS23ResponseDto().result(new ResultDto().numItems(0)));
        when(repository.putRequest(any())).thenReturn(Mono.error(failure));

        StepVerifier.create(registry.submit(payload, INIPEC)).expectErrorSatisfies(error -> assertSame(failure, error)).verify();

        verify(repository).putRequest(argThat(entity -> entity.getStatus() == RequestStatusEnum.WORKED));
        verifyNoMoreInteractions(repository);
    }

    private NationalRegistriesRequest submitAndCapture(RequestStatusEnum status, GatewayDownstreamService nextRegistry) {
        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(registry.submit(payload, nextRegistry)).verifyComplete();

        var captor = ArgumentCaptor.forClass(NationalRegistriesRequest.class);
        verify(repository).putRequest(captor.capture());
        var entity = captor.getValue();
        assertEquals(status, entity.getStatus());
        assertEquals("IPA#" + status.name(), entity.getRegistryStatus());
        assertEquals(IPA, entity.getRegistry());
        assertEquals(nextRegistry, entity.getNextRegistry());
        assertEquals(payload.getCorrelationId(), entity.getCorrelationId());
        assertEquals(payload.getTaxId(), entity.getTaxId());
        assertEquals(payload.getPnNationalRegistriesCxId(), entity.getClientId());
        assertEquals(payload.getRecipientType(), entity.getRecipientType());
        assertEquals(payload.getDomicileType(), entity.getDomicileType());
        assertEquals(REFERENCE_DATE.toString(), entity.getReferenceRequestDate());
        assertNotNull(entity.getTtl());
        return entity;
    }

    private PnNationalRegistriesException httpError(HttpStatus status) {
        return new PnNationalRegistriesException(status.getReasonPhrase(), status.value(), status.getReasonPhrase(),
                null, null, StandardCharsets.UTF_8, IPAPecErrorDto.class);
    }

    private void stubWs23(WS23ResponseDto response) {
        when(ipaClient.callEServiceWS23(payload.getTaxId(), AUTH_ID)).thenReturn(Mono.just(response));
    }

    private WS23ResponseDto ws23Response(int numItems, String address) {
        var first = new DataWS23Dto().codAmm("cod-amm").domicilioDigitale(address);
        return new WS23ResponseDto().result(new ResultDto().numItems(numItems))
                .data(numItems > 1 ? List.of(first, new DataWS23Dto().codAmm("cod-amm-2")) : List.of(first));
    }
}
