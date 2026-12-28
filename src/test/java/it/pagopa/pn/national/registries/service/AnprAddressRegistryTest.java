package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.anpr.AnprClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.constant.RequestStatusEnum;
import it.pagopa.pn.national.registries.converter.AnprConverter;
import it.pagopa.pn.national.registries.entity.CounterModel;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RispostaE002OK;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPROKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.ResidentialAddressDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressResponseDto;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.CounterRepositoryImpl;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.AddressRegistryUtils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.http.HttpStatus;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnprAddressRegistryTest {

    private static final Instant REFERENCE_DATE = Instant.parse("2026-10-10T10:15:30Z");

    private PnAddressGatewayEvent.Payload payload;

    @Mock
    private AnprClient anprClient;

    @Mock
    private AnprConverter anprConverter;

    @Mock
    private CounterRepositoryImpl counterRepository;

    @Mock
    private NationalRegistriesRequestsRepository repository;

    @Mock
    private NationalRegistriesConfig nationalRegistriesConfig;

    @Mock
    private AddressRegistryUtils addressRegistryUtils;

    private AnprAddressRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new AnprAddressRegistry(
                anprConverter,
                anprClient,
                counterRepository,
                repository,
                nationalRegistriesConfig,
                addressRegistryUtils
        );
        payload = payloadWithDate(Date.from(REFERENCE_DATE));
    }

    private static PnAddressGatewayEvent.Payload payloadWithDate(Date date) {
        return PnAddressGatewayEvent.Payload.builder()
                .correlationId("correlationId")
                .taxId("RSSMRA80A01H501U")
                .recipientType("PF")
                .domicileType("PHYSICAL")
                .pnNationalRegistriesCxId("clientId")
                .referenceRequestDate(date)
                .build();
    }

    @Test
    void shouldReturnCorrectRegistryAndAddressType() {
        assertEquals(GatewayDownstreamService.ANPR, registry.registry());
        assertEquals(DomicileType.PHYSICAL, registry.addressType());
    }

    @Test
    void shouldSaveWorkedRequestWithPhysicalAddress() {

        ResidentialAddressDto residence = new ResidentialAddressDto();
        residence.setAddress("Via Roma");

        GetAddressANPROKDto response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of(residence));

        stubSuccessfulLookup(response);

        PhysicalAddressDto physicalAddress = workedResponse();

        assertNotNull(physicalAddress);

        assertEquals("Via Roma", physicalAddress.getAddress());

        verify(anprClient).callEService(argThat(request -> {
                    assertNotNull(request.getCriteriRicerca());
                    return payload.getTaxId().equals(request.getCriteriRicerca().getCodiceFiscale())
                            && payload.getCorrelationId().equals(request.getDatiRichiesta().getMotivoRichiesta())
                            && "C001".equals(request.getDatiRichiesta().getCasoUso())
                            && REFERENCE_DATE
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .toString()
                            .equals(request.getDatiRichiesta().getDataRiferimentoRichiesta())
                            && "1".equals(request.getIdOperazioneClient());
                }
        ));
    }

    @Test
    void shouldSaveWorkedWithoutPhysicalAddressWhenListIsEmpty() {
        GetAddressANPROKDto response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of());
        stubSuccessfulLookup(response);
        PhysicalAddressDto physicalAddress = workedResponse();
        assertNull(physicalAddress);
    }

    @Test
    void shouldSaveWorkedWithoutPhysicalAddressForRecognized404() {
        stubFailedLookup(httpError(404, "EN122"));
        PhysicalAddressDto physicalAddress = workedResponse();
        assertNull(physicalAddress);
    }

    @Test
    void shouldSaveErrorWhenReferenceDateIsMissing() {
        payload = payloadWithDate(null);
        NationalRegistriesRequest item = submitAndCapture(RequestStatusEnum.ERROR);
        assertNull(item.getReferenceRequestDate());
        assertNull(item.getResultPayload());
        verifyNoInteractions(counterRepository, anprClient, anprConverter);
    }

    @Test
    void shouldSaveErrorWhenAnprReturnsBadRequest() {

        PnNationalRegistriesException error = httpError(400, "EN001");
        stubFailedLookup(error);

        NationalRegistriesRequest item = submitAndCapture(RequestStatusEnum.ERROR);
        assertNull(item.getResultPayload());
    }

    @Test
    void shouldPropagateUnhandledAnprErrorsWithoutSaving() {

        PnNationalRegistriesException error = httpError(500, "EN001");
        stubFailedLookup(error);
        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();

        verifyNoInteractions(repository);
    }

    @Test
    void shouldPropagatePersistenceErrorsWithoutReclassifyingThem() {

        PnNationalRegistriesException error = httpError(400, "EN001");
        stubSuccessfulLookup(new GetAddressANPROKDto());
        when(addressRegistryUtils.toCodeSqsDto(eq(payload.getCorrelationId()), eq(GatewayDownstreamService.ANPR),
                eq(DomicileType.PHYSICAL), isNull(), isNull())).thenReturn(new CodeSqsDto());
        when(repository.putRequest(any())).thenReturn(Mono.error(error));

        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();

        verify(repository).putRequest(any());
    }

    @Test
    void shouldNotSetResultPayloadWhenNextRegistryIsPresent() {

        ResidentialAddressDto residence = new ResidentialAddressDto();
        residence.setAddress("Via Roma");

        GetAddressANPROKDto response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of(residence));

        stubSuccessfulLookup(response);

        GatewayDownstreamService nextRegistry =
                java.util.Arrays.stream(GatewayDownstreamService.values())
                        .filter(value -> value != GatewayDownstreamService.ANPR)
                        .findFirst()
                        .orElseThrow();

        when(addressRegistryUtils.toCodeSqsDto(eq(payload.getCorrelationId()), eq(GatewayDownstreamService.ANPR),
                eq(DomicileType.PHYSICAL), any(PhysicalAddressDto.class), isNull())).thenReturn(new CodeSqsDto());
        NationalRegistriesRequest item = submitAndCapture(RequestStatusEnum.WORKED, nextRegistry);
        assertEquals(nextRegistry, item.getNextRegistry());
        assertNull(item.getResultPayload());
    }

    @Test
    void shouldRetrieveAddressAndPassEntityToConverter() {
        NationalRegistriesRequest entity = new NationalRegistriesRequest();
        RispostaE002OK response = new RispostaE002OK();
        GetAddressANPROKDto converted = new GetAddressANPROKDto();
        stubLookup(Mono.just(response));
        when(anprConverter.convertToGetAddressANPROK(response, payload.getTaxId(), entity)).thenReturn(converted);

        StepVerifier.create(registry.retrieveAddress(payload.getTaxId(), payload.getCorrelationId(), payload.getReferenceRequestDate(), entity))
                .expectNext(converted)
                .verifyComplete();

        verify(anprConverter).convertToGetAddressANPROK(response, payload.getTaxId(), entity);
    }

    @Test
    void shouldPropagateRetrieveAddressError() {
        RuntimeException failure = new RuntimeException("ANPR unavailable");
        stubLookup(Mono.error(failure));

        StepVerifier.create(registry.retrieveAddress(payload.getTaxId(), payload.getCorrelationId(), payload.getReferenceRequestDate(), new NationalRegistriesRequest()))
                .expectErrorMatches(error -> error == failure)
                .verify();
    }

    @Test
    void shouldRecognizeOnly404WithEN122() {
        assertTrue(registry.isAnprAddressNotFound(httpError(404, "EN122")));
        assertTrue(registry.isAnprAddressNotFound(httpError(404, "en122")));
        assertFalse(registry.isAnprAddressNotFound(httpError(404, "EN001")));
        assertFalse(registry.isAnprAddressNotFound(httpError(500, "EN122")));
        assertFalse(registry.isAnprAddressNotFound(new RuntimeException("error")));
    }

    @Test
    void shouldConvertAnprResponseToInternalRecipientAddress() {
        ResidentialAddressDto residence = new ResidentialAddressDto();
        residence.setAddress("Via Roma");
        residence.setAddressDetail("Scala A");
        residence.setMunicipality("Roma");
        GetAddressANPROKDto response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of(residence));

        PhysicalAddressResponseDto result = AnprAddressRegistry.convertAnprResponseToInternalRecipientAddress(response, payload.getCorrelationId(), 1);
        assertEquals(1, result.getRecIndex());
        assertEquals(GatewayDownstreamService.ANPR.name(), result.getRegistry());
        assertNotNull(result.getPhysicalAddress());
        assertEquals("Via Roma", result.getPhysicalAddress().getAddress());
        assertEquals("Scala A", result.getPhysicalAddress().getAddressDetails());
        assertEquals("Roma", result.getPhysicalAddress().getMunicipality());
    }

    @Test
    void shouldConvertNullAndEmptyAnprResponseToInternalRecipientAddress() {
        PhysicalAddressResponseDto nullResult = AnprAddressRegistry.convertAnprResponseToInternalRecipientAddress(null, payload.getCorrelationId(), 1);
        GetAddressANPROKDto emptyResponse = new GetAddressANPROKDto();
        emptyResponse.setResidentialAddresses(List.of());
        PhysicalAddressResponseDto emptyResult = AnprAddressRegistry.convertAnprResponseToInternalRecipientAddress(emptyResponse, payload.getCorrelationId(), 2);

        assertNull(nullResult.getPhysicalAddress());
        assertNull(emptyResult.getPhysicalAddress());
        assertEquals(1, nullResult.getRecIndex());
        assertEquals(2, emptyResult.getRecIndex());
        assertEquals(GatewayDownstreamService.ANPR.name(), emptyResult.getRegistry());
    }

    @Test
    void shouldConvertAnprNotFoundErrorToPhysicalAddressSQSMessage() {
        PhysicalAddressResponseDto result = AnprAddressRegistry.anprNotFoundErrorToPhysicalAddressSQSMessage(3);
        assertEquals(3, result.getRecIndex());
        assertEquals(GatewayDownstreamService.ANPR.name(), result.getRegistry());
        assertNull(result.getPhysicalAddress());
    }

    private void stubSuccessfulLookup(GetAddressANPROKDto response) {

        RispostaE002OK clientResponse = new RispostaE002OK();
        stubLookup(Mono.just(clientResponse));
        when(anprConverter.convertToGetAddressANPROK(eq(clientResponse), eq(payload.getTaxId()), any(NationalRegistriesRequest.class))).thenReturn(response);
    }

    private void stubFailedLookup(PnNationalRegistriesException error) {
        stubLookup(Mono.error(error));
    }

    private void stubLookup(Mono<RispostaE002OK> response) {

        CounterModel counter = new CounterModel();
        counter.setCounter(1L);
        when(counterRepository.getCounter("anpr")).thenReturn(Mono.just(counter));
        when(anprClient.callEService(any())).thenReturn(response);
    }

    private PhysicalAddressDto workedResponse() {
        when(addressRegistryUtils.toCodeSqsDto(eq(payload.getCorrelationId()), eq(GatewayDownstreamService.ANPR),
                eq(DomicileType.PHYSICAL), nullable(PhysicalAddressDto.class), isNull()))
                .thenReturn(new CodeSqsDto());
        NationalRegistriesRequest item = submitAndCapture(RequestStatusEnum.WORKED);
        assertEquals(REFERENCE_DATE.toString(), item.getReferenceRequestDate());
        ArgumentCaptor<PhysicalAddressDto> captor = ArgumentCaptor.forClass(PhysicalAddressDto.class);
        verify(addressRegistryUtils).toCodeSqsDto(eq(payload.getCorrelationId()), eq(GatewayDownstreamService.ANPR),
                eq(DomicileType.PHYSICAL), captor.capture(), isNull());
        verify(addressRegistryUtils).processGatewayResponse(eq(payload.getCorrelationId()), same(item),
                eq(it.pagopa.pn.national.registries.constant.RecipientType.PF), any(CodeSqsDto.class));
        return captor.getValue();
    }

    private NationalRegistriesRequest submitAndCapture(RequestStatusEnum status) {
        return submitAndCapture(status, null);
    }

    private NationalRegistriesRequest submitAndCapture(
            RequestStatusEnum status,
            GatewayDownstreamService nextRegistry) {

        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        Mono<Void> result = registry.submit(payload, nextRegistry);

        StepVerifier.create(result).verifyComplete();

        ArgumentCaptor<NationalRegistriesRequest> captor = ArgumentCaptor.forClass(NationalRegistriesRequest.class);
        verify(repository).putRequest(captor.capture());
        NationalRegistriesRequest item = captor.getValue();
        assertEquals(status, item.getStatus());
        assertEquals(GatewayDownstreamService.ANPR, item.getRegistry());
        assertEquals("ANPR#" + status.name(), item.getRegistryStatus());
        assertEquals(nextRegistry, item.getNextRegistry());
        assertEquals(payload.getCorrelationId(), item.getCorrelationId());
        assertEquals(payload.getTaxId(), item.getTaxId());
        assertEquals(payload.getRecipientType(), item.getRecipientType());
        assertEquals(payload.getDomicileType(), item.getDomicileType());
        assertEquals(payload.getPnNationalRegistriesCxId(), item.getClientId());

        return item;
    }

    private PnNationalRegistriesException httpError(int status, String code) {
        String body = """
            {"codiceErroreAnomalia":"%s"}
               \s""".formatted(code);

        return new PnNationalRegistriesException("ANPR error", status, HttpStatus.valueOf(status).getReasonPhrase(), null, body.getBytes(UTF_8), UTF_8, Object.class);
    }
}
