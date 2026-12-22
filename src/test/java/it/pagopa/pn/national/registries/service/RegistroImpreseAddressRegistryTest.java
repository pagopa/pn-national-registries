package it.pagopa.pn.national.registries.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import it.pagopa.pn.commons.exceptions.PnInternalException;
import it.pagopa.pn.national.registries.client.infocamere.InfoCamereClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.config.PnNationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.InfoCamereConverter;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.LegalAddress;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.AddressInternalResult;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.ERROR;
import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.WORKED;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.INAD;
import static it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService.REGISTRO_IMPRESE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RegistroImpreseAddressRegistryTest {

    private static final Instant REFERENCE_DATE = Instant.parse("2026-10-10T10:15:30Z");
    private static final int TTL_SECONDS = 3600;

    private enum LegacyErrorIndicator {
        CODE,
        DESCRIPTION,
        APP_NAME,
        TIMESTAMP
    }

    @Mock
    private InfoCamereClient infoCamereClient;
    @Mock
    private NationalRegistriesRequestsRepository repository;

    private final ObjectMapper mapper = new ObjectMapper();
    private PnAddressGatewayEvent.Payload payload;
    private RegistroImpreseAddressRegistry registry;

    @BeforeEach
    void setUp() {
        new PnNationalRegistriesConfig().postProcessAfterInitialization(mapper, "objectMapper");
        GatewayUtils gatewayUtils = new GatewayUtils(mapper);
        NationalRegistriesConfig config = new NationalRegistriesConfig();
        config.setBatchRequestTtl(TTL_SECONDS);
        registry = new RegistroImpreseAddressRegistry(
                infoCamereClient, new InfoCamereConverter(config, gatewayUtils),
                repository, config, gatewayUtils);
        payload = payloadWithDate(Date.from(REFERENCE_DATE));
    }

    @Test
    void shouldReturnCorrectRegistryAndAddressType() {
        assertEquals(REGISTRO_IMPRESE, registry.registry());
        assertEquals(DomicileType.PHYSICAL, registry.addressType());
    }

    @Test
    void shouldReturnFoundWhenLegalAddressIsPresent() {
        stubLookup(Mono.just(responseWithAddress()));

        StepVerifier.create(registry.retrieveAddress(payload.getTaxId(), payload.getCorrelationId()))
                .assertNext(result -> {
                    AddressInternalResult.Found found =
                            assertInstanceOf(AddressInternalResult.Found.class, result);
                    assertEquals("Via Roma 1", found.codeSqsDto().getPhysicalAddress().getAddress());
                })
                .verifyComplete();

        verify(infoCamereClient).getLegalAddress(payload.getTaxId());
    }

    @Test
    void shouldReturnFoundWithEmptyAddressWhenResponseHasNoLegalAddressAndNoError() {
        stubLookup(Mono.just(responseWithoutAddress(false)));

        StepVerifier.create(registry.retrieveAddress(payload.getTaxId(), payload.getCorrelationId()))
                .assertNext(result -> {
                    AddressInternalResult.Found found =
                            assertInstanceOf(AddressInternalResult.Found.class, result);

                    PhysicalAddressDto address = found.codeSqsDto().getPhysicalAddress();
                    assertNotNull(address);
                    assertNull(address.getAddress());
                    assertNull(address.getMunicipality());
                    assertNull(address.getProvince());
                    assertNull(address.getZip());
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnNotFoundForLegacyErrorBody() {
        stubLookup(Mono.just(responseWithoutAddress(true)));

        StepVerifier.create(registry.retrieveAddress(payload.getTaxId(), payload.getCorrelationId()))
                .assertNext(result -> {
                    AddressInternalResult.NotFound notFound =
                            assertInstanceOf(AddressInternalResult.NotFound.class, result);
                    assertNull(notFound.codeSqsDto().getPhysicalAddress());
                })
                .verifyComplete();
    }

    @ParameterizedTest
    @EnumSource(LegacyErrorIndicator.class)
    void shouldReturnNotFoundForEachLegacyErrorIndicator(LegacyErrorIndicator indicator) {
        AddressRegistroImprese response = new AddressRegistroImprese();
        response.setCf(payload.getTaxId());

        switch (indicator) {
            case CODE -> response.setCode("err-sede");
            case DESCRIPTION -> response.setDescription("description");
            case APP_NAME -> response.setAppName("appName");
            case TIMESTAMP -> response.setTimestamp("2026-10-10T10:15:30Z");
        }

        stubLookup(Mono.just(response));

        StepVerifier.create(registry.retrieveAddress(payload.getTaxId(), payload.getCorrelationId()))
                .assertNext(result -> {
                    AddressInternalResult.NotFound notFound =
                            assertInstanceOf(AddressInternalResult.NotFound.class, result);
                    assertNull(notFound.codeSqsDto().getPhysicalAddress());
                })
                .verifyComplete();
    }

    @Test
    void shouldSaveFinalWorkedEntityWithPositiveResponse() throws Exception {
        stubLookup(Mono.just(responseWithAddress()));

        NationalRegistriesRequest entity = submitAndCapture(WORKED, INAD);
        assertNull(entity.getNextRegistry());

        PhysicalAddressDto address = gatewayResponse(entity).getPayload().getPhysicalAddress();
        assertNotNull(address);
        assertEquals("Via Roma 1", address.getAddress());
        assertEquals("Roma", address.getMunicipality());
        assertEquals("RM", address.getProvince());
        assertEquals("00100", address.getZip());
        assertFalse(serializedPayload(entity).containsKey("error"));
    }

    @Test
    void shouldSaveFinalWorkedEntityWithExplicitNullPhysicalAddressForLegacyErrorBody() throws Exception {
        stubLookup(Mono.just(responseWithoutAddress(true)));

        NationalRegistriesRequest entity = submitAndCapture(WORKED, INAD);
        assertNull(entity.getNextRegistry());
        assertNull(gatewayResponse(entity).getPayload().getPhysicalAddress());

        Map<?, ?> serialized = serializedPayload(entity);
        assertTrue(serialized.containsKey("physicalAddress"));
        assertNull(serialized.get("physicalAddress"));
        assertFalse(serialized.containsKey("error"));
    }

    @Test
    void shouldAllowMissingReferenceRequestDate() {
        payload = payloadWithDate(null);
        stubLookup(Mono.just(responseWithAddress()));

        NationalRegistriesRequest entity = submitAndCapture(WORKED, null);

        assertNull(entity.getReferenceRequestDate());
    }

    @Test
    void shouldSaveErrorWithCurrentRegistryAndRequestDataForHttp400() {
        stubLookup(Mono.error(httpError(400)));

        NationalRegistriesRequest entity = submitAndCapture(ERROR, INAD);

        assertEquals(INAD, entity.getNextRegistry());
        assertNull(entity.getResultPayload());
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 404, 429, 500, 503})
    void shouldPropagateOtherHttpErrorsWithoutSaving(int status) {
        PnNationalRegistriesException error = httpError(status);
        stubLookup(Mono.error(error));

        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();

        verifyNoInteractions(repository);
    }

    @Test
    void shouldPropagateTechnicalErrorsWithoutSavingEmptyAddress() {
        IllegalStateException error = new IllegalStateException("Connection failed");
        stubLookup(Mono.error(error));

        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();

        verifyNoInteractions(repository);
    }

    @Test
    void shouldPropagateEmptyClientResponseWithoutSaving() {
        stubLookup(Mono.empty());

        StepVerifier.create(registry.submit(payload, null))
                .expectError(PnInternalException.class)
                .verify();

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 500})
    void shouldPropagatePersistenceErrorsWithoutReclassifyingThem(int status) {
        stubLookup(Mono.just(responseWithAddress()));
        PnNationalRegistriesException error = httpError(status);
        when(repository.putRequest(any())).thenReturn(Mono.error(error));

        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();

        verify(repository).putRequest(any());
    }

    private static PnAddressGatewayEvent.Payload payloadWithDate(Date date) {
        return PnAddressGatewayEvent.Payload.builder()
                .correlationId("correlationId")
                .taxId("12345678901")
                .recipientType("PG")
                .domicileType("PHYSICAL")
                .pnNationalRegistriesCxId("clientId")
                .referenceRequestDate(date)
                .build();
    }

    private AddressRegistroImprese responseWithAddress() {
        LegalAddress address = new LegalAddress();
        address.setToponimo("Via");
        address.setVia("Roma");
        address.setnCivico("1");
        address.setComune("Roma");
        address.setProvincia("RM");
        address.setCap("00100");

        AddressRegistroImprese response = new AddressRegistroImprese();
        response.setCf(payload.getTaxId());
        response.setIndirizzoLocalizzazione(address);
        return response;
    }

    private AddressRegistroImprese responseWithoutAddress(boolean errorBody) {
        AddressRegistroImprese response = new AddressRegistroImprese();
        response.setCf(payload.getTaxId());
        if (errorBody) {
            response.setCode("err-sede");
            response.setDescription("description");
            response.setAppName("appName");
        }
        return response;
    }

    private void stubLookup(Mono<AddressRegistroImprese> response) {
        when(infoCamereClient.getLegalAddress(payload.getTaxId())).thenReturn(response);
    }

    private NationalRegistriesRequest submitAndCapture(
            RequestStatusEnum status, GatewayDownstreamService nextRegistry) {
        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(registry.submit(payload, nextRegistry)).verifyComplete();

        ArgumentCaptor<NationalRegistriesRequest> captor = ArgumentCaptor.forClass(NationalRegistriesRequest.class);
        verify(repository).putRequest(captor.capture());
        NationalRegistriesRequest entity = captor.getValue();
        assertEquals(status, entity.getStatus());
        assertEquals(REGISTRO_IMPRESE, entity.getRegistry());
        assertEquals("REGISTRO_IMPRESE#" + status.name(), entity.getRegistryStatus());
        assertEquals(payload.getTaxId(), entity.getTaxId());
        assertEquals(payload.getCorrelationId(), entity.getCorrelationId());
        assertEquals(payload.getRecipientType(), entity.getRecipientType());
        assertEquals(payload.getDomicileType(), entity.getDomicileType());
        assertEquals(payload.getPnNationalRegistriesCxId(), entity.getClientId());
        assertEquals(payload.getReferenceRequestDate() == null ? null : REFERENCE_DATE.toString(),
                entity.getReferenceRequestDate());
        assertNotNull(entity.getCreatedAt());
        assertNotNull(entity.getTtl());
        assertTrue(entity.getTtl() >= entity.getCreatedAt().plusSeconds(TTL_SECONDS).getEpochSecond());
        return entity;
    }

    private GatewayResponse gatewayResponse(NationalRegistriesRequest entity) throws Exception {
        assertNotNull(entity.getResultPayload());
        GatewayResponse response = mapper.readValue(entity.getResultPayload(), GatewayResponse.class);
        assertEquals(payload.getPnNationalRegistriesCxId(), response.getClientId());
        assertEquals(payload.getCorrelationId(), response.getPayload().getCorrelationId());
        assertEquals(REGISTRO_IMPRESE.name(), response.getPayload().getRegistry());
        assertEquals("PHYSICAL", response.getPayload().getAddressType());
        return response;
    }

    private Map<?, ?> serializedPayload(NationalRegistriesRequest entity) {
        return JsonPath.parse(entity.getResultPayload()).read("$.payload");
    }

    private PnNationalRegistriesException httpError(int status) {
        return new PnNationalRegistriesException(
                "InfoCamere error", status, HttpStatus.valueOf(status).getReasonPhrase(),
                null, new byte[0], UTF_8, Object.class);
    }
}