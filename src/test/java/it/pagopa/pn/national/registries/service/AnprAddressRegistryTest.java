package it.pagopa.pn.national.registries.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.pagopa.pn.national.registries.client.anpr.AnprClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.config.PnNationalRegistriesConfig;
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
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.CounterRepositoryImpl;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.AddressRegistryUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnprAddressRegistryTest {

    private static final Instant REFERENCE_DATE = Instant.parse("2026-10-10T10:15:30Z");

    private final ObjectMapper mapper = new ObjectMapper();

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

    private AnprAddressRegistry registry;

    @BeforeEach
    void setUp() {
        new PnNationalRegistriesConfig().postProcessAfterInitialization(mapper, "objectMapper");
        AddressRegistryUtils addressRegistryUtils = new AddressRegistryUtils(new ObjectMapper());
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
    void shouldSaveWorkedRequestWithPhysicalAddress() throws Exception {

        ResidentialAddressDto residence = new ResidentialAddressDto();
        residence.setAddress("Via Roma");

        GetAddressANPROKDto response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of(residence));

        stubSuccessfulLookup(response);

        GatewayResponse gatewayResponse = workedResponse();

        assertNotNull(gatewayResponse.getPayload().getPhysicalAddress());

        assertEquals("Via Roma", gatewayResponse.getPayload().getPhysicalAddress().getAddress());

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
    void shouldSaveWorkedWithoutPhysicalAddressWhenListIsEmpty() throws Exception {
        GetAddressANPROKDto response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of());
        stubSuccessfulLookup(response);
        GatewayResponse gatewayResponse = workedResponse();
        assertNull(gatewayResponse.getPayload().getPhysicalAddress());
    }

    @Test
    void shouldSaveWorkedWithoutPhysicalAddressForRecognized404() throws Exception {
        stubFailedLookup(httpError(404, "EN122"));
        GatewayResponse gatewayResponse = workedResponse();
        assertNull(gatewayResponse.getPayload().getPhysicalAddress());
    }

    @Test
    void shouldSaveErrorWhenReferenceDateIsMissing() {
        payload = payloadWithDate(null);
        NationalRegistriesRequest item = submitAndCapture(RequestStatusEnum.ERROR);
        assertNull(item.getReferenceRequestDate());
        assertNull(item.getResultPayload());verifyNoInteractions(counterRepository, anprClient, anprConverter);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 404, 429, 500})
    void shouldPropagateUnhandledAnprErrorsWithoutSaving(int status) {

        PnNationalRegistriesException error = httpError(status, "EN001");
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

        NationalRegistriesRequest item = submitAndCapture(RequestStatusEnum.WORKED, nextRegistry);
        assertEquals(nextRegistry, item.getNextRegistry());
        assertNull(item.getResultPayload());
    }

    private void stubSuccessfulLookup(GetAddressANPROKDto response) {

        RispostaE002OK clientResponse = new RispostaE002OK();
        stubLookup(Mono.just(clientResponse));
        when(anprConverter.convertToGetAddressANPROK(clientResponse, payload.getTaxId(), null)).thenReturn(response);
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

    private GatewayResponse workedResponse() throws Exception {
        NationalRegistriesRequest item = submitAndCapture(RequestStatusEnum.WORKED);
        assertEquals(REFERENCE_DATE.toString(), item.getReferenceRequestDate());
        assertNotNull(item.getResultPayload());
        GatewayResponse response = mapper.readValue(item.getResultPayload(), GatewayResponse.class);
        assertEquals(payload.getPnNationalRegistriesCxId(), response.getClientId());
        assertEquals(payload.getCorrelationId(), response.getPayload().getCorrelationId());
        assertEquals("ANPR", response.getPayload().getRegistry());
        assertEquals("PHYSICAL", response.getPayload().getAddressType());
        return response;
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