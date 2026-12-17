package it.pagopa.pn.national.registries.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.pagopa.pn.national.registries.client.anpr.AnprClient;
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
import it.pagopa.pn.national.registries.utils.GatewayUtils;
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
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnprAddressRegistryTest {

    private static final Instant REFERENCE_DATE = Instant.parse("2026-10-10T10:15:30Z");
    private final ObjectMapper mapper = new ObjectMapper();
    private PnAddressGatewayEvent.Payload payload = payloadWithDate(Date.from(REFERENCE_DATE));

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

    @Mock
    private AnprClient anprClient;
    @Mock
    private AnprConverter anprConverter;
    @Mock
    private CounterRepositoryImpl counterRepository;
    @Mock
    private NationalRegistriesRequestsRepository repository;
    private AnprAddressRegistry registry;

    @BeforeEach
    void setUp() {
        new PnNationalRegistriesConfig().postProcessAfterInitialization(mapper, "objectMapper");
        var gatewayUtils = new GatewayUtils(mapper);
        registry = new AnprAddressRegistry(anprConverter, anprClient, counterRepository, gatewayUtils, repository);
    }

    @Test
    void savesOnlyTheFinalWorkedRequestWithThePhysicalAddress() throws Exception {
        assertEquals(DomicileType.PHYSICAL, registry.addressType());
        var residence = new ResidentialAddressDto();
        residence.setAddress("Via Roma");
        var response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of(residence));
        stubSuccessfulLookup(response);

        assertEquals("Via Roma", workedResponse().getPayload().getPhysicalAddress().getAddress());
        verify(anprClient).callEService(argThat(request ->
                payload.getTaxId().equals(request.getCriteriRicerca().getCodiceFiscale())
                        && payload.getCorrelationId().equals(request.getDatiRichiesta().getMotivoRichiesta())
                        && REFERENCE_DATE.atZone(ZoneId.systemDefault()).toLocalDate().toString()
                                .equals(request.getDatiRichiesta().getDataRiferimentoRichiesta())));
    }

    @Test
    void savesWorkedWithoutPhysicalAddressWhenResidentialAddressesAreEmpty() throws Exception {
        var response = new GetAddressANPROKDto();
        response.setResidentialAddresses(List.of());
        stubSuccessfulLookup(response);

        assertNull(workedResponse().getPayload().getPhysicalAddress());
    }

    @Test
    void savesWorkedWithoutPhysicalAddressForRecognized404() throws Exception {
        stubFailedLookup(httpError(404, "EN122"));

        assertNull(workedResponse().getPayload().getPhysicalAddress());
    }

    @Test
    void savesErrorWithOriginalRequestDataFor400() {
        stubFailedLookup(httpError(400, "EN001"));

        var item = submitAndCapture(RequestStatusEnum.ERROR);
        assertEquals(REFERENCE_DATE.toString(), item.getReferenceRequestDate());
        assertNull(item.getResultPayload());
    }

    @Test
    void savesErrorEvenWhenAnprRejectsAMissingDateSynchronously() {
        payload = payloadWithDate(null);
        assertNull(submitAndCapture(RequestStatusEnum.ERROR).getReferenceRequestDate());
        verifyNoInteractions(counterRepository, anprClient, anprConverter);
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 429, 500})
    void propagatesUnhandledErrorsWithoutWritingAnItem(int status) {
        var error = httpError(status, "EN001");
        stubFailedLookup(error);

        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();
        verifyNoInteractions(repository);
    }

    @Test
    void propagatesPersistenceFailuresWithoutReclassifyingThem() {
        var error = httpError(400, "EN001");
        stubSuccessfulLookup(new GetAddressANPROKDto());
        when(repository.putRequest(any())).thenReturn(Mono.error(error));

        StepVerifier.create(registry.submit(payload, null))
                .expectErrorMatches(thrown -> thrown == error)
                .verify();
        verify(repository).putRequest(any());
    }

    private void stubSuccessfulLookup(GetAddressANPROKDto response) {
        var clientResponse = new RispostaE002OK();
        stubLookup(Mono.just(clientResponse));
        when(anprConverter.convertToGetAddressANPROK(clientResponse, payload.getTaxId())).thenReturn(response);
    }

    private void stubFailedLookup(PnNationalRegistriesException error) {
        stubLookup(Mono.error(error));
    }

    private void stubLookup(Mono<RispostaE002OK> response) {
        var counter = new CounterModel();
        counter.setCounter(1L);
        when(counterRepository.getCounter("anpr")).thenReturn(Mono.just(counter));
        when(anprClient.callEService(any())).thenReturn(response);
    }

    private GatewayResponse workedResponse() throws Exception {
        var item = submitAndCapture(RequestStatusEnum.WORKED);
        assertEquals(REFERENCE_DATE.toString(), item.getReferenceRequestDate());
        assertTrue(mapper.readTree(item.getResultPayload()).path("payload").has("physicalAddress"));
        var response = mapper.readValue(item.getResultPayload(), GatewayResponse.class);
        assertEquals(payload.getPnNationalRegistriesCxId(), response.getClientId());
        assertEquals(payload.getCorrelationId(), response.getPayload().getCorrelationId());
        assertEquals("ANPR", response.getPayload().getRegistry());
        assertEquals("PHYSICAL", response.getPayload().getAddressType());
        return response;
    }

    private NationalRegistriesRequest submitAndCapture(RequestStatusEnum status) {
        when(repository.putRequest(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        var result = registry.submit(payload, null);
        verifyNoInteractions(counterRepository, anprClient, repository);
        StepVerifier.create(result).verifyComplete();

        var captor = ArgumentCaptor.forClass(NationalRegistriesRequest.class);
        verify(repository).putRequest(captor.capture());
        var item = captor.getValue();
        assertEquals(status, item.getStatus());
        assertEquals(GatewayDownstreamService.ANPR, item.getRegistry());
        assertEquals("ANPR#" + status.name(), item.getRegistryStatus());
        assertNull(item.getNextRegistry());
        assertEquals(payload.getCorrelationId(), item.getCorrelationId());
        assertEquals(payload.getTaxId(), item.getTaxId());
        assertEquals(payload.getRecipientType(), item.getRecipientType());
        assertEquals(payload.getDomicileType(), item.getDomicileType());
        assertEquals(payload.getPnNationalRegistriesCxId(), item.getClientId());
        return item;
    }

    private PnNationalRegistriesException httpError(int status, String code) {
        return new PnNationalRegistriesException("ANPR error", status, HttpStatus.valueOf(status).getReasonPhrase(),
                null, ("{\"codiceErroreAnomalia\":\"%s\"}".formatted(code)).getBytes(UTF_8), UTF_8, Object.class);
    }
}