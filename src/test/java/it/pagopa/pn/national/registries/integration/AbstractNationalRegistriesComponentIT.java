package it.pagopa.pn.national.registries.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import it.pagopa.pn.national.registries.BaseTest;
import it.pagopa.pn.national.registries.client.agenziaentrate.AdELegalClient;
import it.pagopa.pn.national.registries.client.agenziaentrate.CheckCfClient;
import it.pagopa.pn.national.registries.client.anpr.AnprClient;
import it.pagopa.pn.national.registries.client.inad.InadClient;
import it.pagopa.pn.national.registries.client.infocamere.InfoCamereClient;
import it.pagopa.pn.national.registries.client.ipa.IpaClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ade.v1.api.VerificheApi;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RispostaE002OK;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoCivicoInterno;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoCodiceFiscale;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoComune;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoDatiSoggettiEnte;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoGeneralita;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoIndirizzo;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoListaSoggetti;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoNumeroCivico;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoResidenza;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoToponimo;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.ElementDigitalAddress;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.MotivationTermination;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.ResponseRequestDigitalAddress;
import it.pagopa.pn.national.registries.generated.openapi.msclient.inad.v1.dto.UsageInfo;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.LegalAddress;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.DataWS05Dto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.DataWS23Dto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.ResultDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS05ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.msclient.ipa.v1.dto.WS23ResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.AddressOKDto;
import it.pagopa.pn.national.registries.middleware.queue.consumer.GatewayInputsHandler;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.GatewayResponse;
import it.pagopa.pn.national.registries.model.InternalCodeSqsDto;
import it.pagopa.pn.national.registries.model.anpr.AnprResponseKO;
import it.pagopa.pn.national.registries.service.SqsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

/**
 * Base degli IT sui flussi PHYSICAL (ANPR per PF, Registro Imprese per PG).
 * <p>
 * Tutte le sottoclassi condividono la stessa configurazione e gli stessi bean mockati/spy, quindi Spring
 * crea (e LocalStack avvia) un solo contesto per l'intera suite. Per non pagare il costo di svuotare code e
 * tabelle prima di ogni test, ogni test usa correlationId univoci ({@link #newCorrelationId(String)}) e legge
 * solo i propri dati.
 */
@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
@TestPropertySource(properties = {
        "spring.cloud.aws.sqs.enabled=false",
        "pn.national-registries.anpr.address-composition-mode=MINIMAL",
        "pn.national-registries.anpr.address-max-length=44",
        "pn.national-registries.enable-cx-id-validation=true",
        "pn.national-registries.query-limit=20",
        "pn.national-registries.dao.counter-table-name=pn-counter",
        "pn.national-registries.environment-type=DEV",
        "pn.national-registries.custom-retry-max-attempts=3",
        "pn.national-registries.dao.requests-table-name=pn-NationalRegistriesRequests",
        "pn.national-registries.dao.shedlock-table-name=pn-nationalRegistriesShedLock",
        "pn.national-registries.batch-request-ttl=1209600",
        "pn.national-registries.inipec.batch-request-pk-separator=~",
        "pn.national-registries.inipec.request-max-retry=3",
        "pn.national-registries.inipec.max-batch-size=6250",
        "pn.national-registries.inipec.request-recovery-after=3600",
        "pn.national-registries.inipec.request-batch-job-delay=30000",
        "pn.national-registries.inipec.request-batch-job-lock-at-most=27000",
        "pn.national-registries.inipec.request-batch-job-lock-at-least=22000",
        "pn.national-registries.inipec.request-recovery-delay=30000",
        "pn.national-registries.inipec.polling-error-max-retry=3",
        "pn.national-registries.inipec.polling-in-progress-max-retry=24",
        "pn.national-registries.inipec.polling-recovery-after=3600",
        "pn.national-registries.inipec.polling-first-attempt-delay-seconds-per-cf=0",
        "pn.national-registries.inipec.polling-first-attempt-fixed-delay-seconds=0",
        "pn.national-registries.inad.max-batch-size=2",
        "pn.national-registries.inad.request-oldest-max-waiting-seconds=60",
        "pn.national-registries.inad.polling-first-attempt-delay-seconds-per-cf=0",
        "pn.national-registries.inad.polling-first-attempt-fixed-delay-seconds=0",
        "pn.national-registries.pdnd.base-url=http://localhost:1080/nationalregistriesmock/",
        "pn.national-registries.anpr.base-url=http://localhost:1080/nationalregistriesmock/",
        "pn.national-registries.ade.legal-base-url=http://localhost:1080/nationalregistriesmock/",
        "pn.national-registries.ade.check-cf-base-url=http://localhost:1080/nationalregistriesmock/",
        "pn.national-registries.ade.auth=/pn-national-registries/ade-api-cert",
        "pn.national-registries.ade.legal-name-id=15376371009/YHR",
        "pn.national-registries.inad.base-url=http://localhost:1080/nationalregistriesmock/",
        "pn.national-registries.infocamere.base-url=http://localhost:1080/nationalregistriesmock/ic/ce/wspa/wspa/rest/",
        "pn.national-registries.infocamere.connection-timeout-millis=4000",
        "pn.national-registries.infocamere.read-timeout-millis=15000",
        "pn.national-registries.infocamere.max-retry-attempts=1",
        "pn.national-registries.ipa.base-url=http://localhost:1080/nationalregistriesmock/",
        "pn.national-registries.anpr.pdnd-client-secret=pn-national-registries/pdnd/ANPR",
        "pn.national-registries.anpr.trust-secret=pn-national-registries/anpr/auth",
        "pn.national-registries.ade.legal-trust-secret=pn-national-registries/ade/auth",
        "pn.national-registries.ade.check-cf-pdnd-client-secret=pn-national-registries/pdnd/CheckCF",
        "pn.national-registries.ade.check-cf-trust-secret=pn-national-registries/CheckCF/auth-rest",
        "pn.national-registries.inad.pdnd-client-secret=pn-national-registries/pdnd/INAD",
        "pn.national-registries.infocamere.cert-path=/pn-national-registries/infocamere-cert",
        "pn.national-registries.infocamere.client-id=a7e152cac460917f3123cc2410f5a8d2",
        "pn.national-registries.ipa.secret=pn-national-registries/ipa",
        "pn.national-registries.topic.output-queue-name=pn-national_registry_gateway_outputs",
        "pn.national-registries.topic.gateway-response-queue-name=pn-national_registry_gateway_responses",
        "pn.national-registries.topic.input-queue-name=pn-national_registry_gateway_inputs",
        "pn.national-registries.topic.input-dlq-queue-name=pn-national_registry_gateway_inputs-DLQ",
        "pn.national-registries.health-check-path=/actuator/health"
})
public abstract class AbstractNationalRegistriesComponentIT extends BaseTest.WithLocalStack {

    protected static final String INPUT_QUEUE = "pn-national_registry_gateway_inputs";
    protected static final String NATIONAL_REGISTRIES_REQUESTS_TABLE = "pn-NationalRegistriesRequests";
    protected static final String CX_ID = "pn-delivery";
    protected static final String VALID_PF_CF = "PLTPLT80A01H501C";
    protected static final String OTHER_PF_CF = "RSSMRA80A01H501U";
    protected static final String VALID_PG_PIVA = "75120855137";
    protected static final String DEFAULT_COMPOSITION_MODE = "MINIMAL";
    protected static final String REFERENCE_REQUEST_DATE = "2026-10-10T10:15:30.000Z";

    @MockitoBean
    protected CheckCfClient checkCfClient;

    @MockitoBean
    protected AdELegalClient adELegalClient;

    @MockitoBean
    protected AnprClient anprClient;

    @MockitoBean
    protected InadClient inadClient;

    @MockitoBean
    protected InfoCamereClient infoCamereClient;

    @MockitoBean
    protected IpaClient ipaClient;

    @MockitoBean
    protected VerificheApi verificheApi;

    @MockitoSpyBean
    protected SqsService sqsService;

    @Autowired
    protected ApplicationContext applicationContext;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected SqsAsyncClient sqsAsyncClient;

    @Autowired
    protected DynamoDbClient dynamoDbClient;

    @Autowired
    protected GatewayInputsHandler gatewayInputsHandler;

    @Autowired
    protected NationalRegistriesConfig nationalRegistriesConfig;

    protected WebTestClient webTestClient;

    @BeforeEach
    void initComponentBase() {
        webTestClient = WebTestClient.bindToApplicationContext(applicationContext)
                .configureClient()
                .responseTimeout(Duration.ofSeconds(10))
                .build();
    }

    @AfterEach
    void restoreDefaultCompositionMode() {
        nationalRegistriesConfig.getAnpr().setAddressCompositionMode(DEFAULT_COMPOSITION_MODE);
    }

    protected static String newCorrelationId(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    /**
     * La modalità di composizione è letta a ogni richiesta, quindi può essere cambiata nello stesso contesto Spring.
     */
    protected void setAnprCompositionMode(String mode) {
        nationalRegistriesConfig.getAnpr().setAddressCompositionMode(mode);
    }

    // ---------------------------------------------------------------- Gateway asincrono

    /**
     * Invoca POST /national-registries-private/{PF|PG}/addresses (dominio PHYSICAL) senza scrivere su SQS:
     * il messaggio che sarebbe stato accodato viene solo catturato dallo spy di {@link SqsService}.
     */
    protected AddressOKDto postAsyncPhysicalRequest(String recipientType, String taxId, String correlationId) {
        doReturn(Mono.empty()).when(sqsService).pushToInputQueue(any(InternalCodeSqsDto.class));
        return postGatewayAddresses(recipientType, taxId, correlationId, true)
                .expectStatus().isOk()
                .expectBody(AddressOKDto.class)
                .returnResult()
                .getResponseBody();
    }

    /**
     * Come {@link #postAsyncPhysicalRequest}, ma il messaggio viene scritto sulla coda di input reale.
     */
    protected AddressOKDto postAsyncPhysicalRequestOnRealQueue(String recipientType, String taxId, String correlationId) {
        return postGatewayAddresses(recipientType, taxId, correlationId, true)
                .expectStatus().isOk()
                .expectBody(AddressOKDto.class)
                .returnResult()
                .getResponseBody();
    }

    protected WebTestClient.ResponseSpec postGatewayAddresses(String recipientType, String taxId, String correlationId, boolean withCxId) {
        return postGatewayAddresses(recipientType, taxId, correlationId, "PHYSICAL", withCxId);
    }

    protected WebTestClient.ResponseSpec postGatewayAddresses(String recipientType, String taxId, String correlationId, String domicileType, boolean withCxId) {
        WebTestClient.RequestBodySpec request = webTestClient.post()
                .uri("/national-registries-private/" + recipientType + "/addresses")
                .contentType(MediaType.APPLICATION_JSON);
        if (withCxId) {
            request.header("pn-national-registries-cx-id", CX_ID);
        }
        return request
                .bodyValue("""
                        {"filter":{"taxId":"%s","correlationId":"%s","domicileType":"%s","referenceRequestDate":"%s"}}
                        """.formatted(taxId, correlationId, domicileType, REFERENCE_REQUEST_DATE))
                .exchange();
    }

    /**
     * Invoca il Gateway (dominio indicato), legge dalla coda di input reale il messaggio accodato e lo elabora
     * con il consumer, come farebbe il listener (disabilitato nei test).
     */
    protected void submitFromRealQueueAndConsume(String recipientType, String taxId, String correlationId, String domicileType) {
        postGatewayAddresses(recipientType, taxId, correlationId, domicileType, true).expectStatus().isOk();
        consume(receiveInputMessage(correlationId)
                .orElseThrow(() -> new AssertionError("Input queue message not found for " + correlationId)));
    }

    /**
     * Restituisce il messaggio che il Gateway ha accodato per la correlazione indicata.
     */
    protected PnAddressGatewayEvent.Payload capturedGatewayInput(String correlationId) {
        ArgumentCaptor<InternalCodeSqsDto> captor = ArgumentCaptor.forClass(InternalCodeSqsDto.class);
        verify(sqsService, atLeastOnce()).pushToInputQueue(captor.capture());
        InternalCodeSqsDto dto = captor.getAllValues().stream()
                .filter(value -> correlationId.equals(value.getCorrelationId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No message pushed to input queue for " + correlationId));
        return PnAddressGatewayEvent.Payload.builder()
                .correlationId(dto.getCorrelationId())
                .taxId(dto.getTaxId())
                .referenceRequestDate(dto.getReferenceRequestDate())
                .domicileType(dto.getDomicileType())
                .recipientType(dto.getRecipientType())
                .pnNationalRegistriesCxId(dto.getPnNationalRegistriesCxId())
                .build();
    }

    /**
     * Pubblica la richiesta sul Gateway (senza SQS) e la elabora con il consumer, come farebbe il listener.
     */
    protected void submitAndConsume(String recipientType, String taxId, String correlationId) {
        postAsyncPhysicalRequestOnRealQueue(recipientType, taxId, correlationId);
        consume(capturedGatewayInput(correlationId));
    }

    protected void consume(PnAddressGatewayEvent.Payload payload) {
        gatewayInputsHandler.pnNationalRegistriesGatewayRequestConsumer(MessageBuilder.withPayload(payload).build());
    }

    protected List<Map<String, AttributeValue>> findRequests(String correlationId) {
        return dynamoDbClient.query(builder -> builder
                        .tableName(NATIONAL_REGISTRIES_REQUESTS_TABLE)
                        .keyConditionExpression("correlationId = :correlationId")
                        .expressionAttributeValues(Map.of(":correlationId", AttributeValue.builder().s(correlationId).build())))
                .items();
    }

    protected Map<String, AttributeValue> findSingleRequest(String correlationId) {
        List<Map<String, AttributeValue>> items = findRequests(correlationId);
        assertEquals(1, items.size(), "Expected exactly one persisted request for " + correlationId);
        return items.getFirst();
    }

    protected GatewayResponse readResultPayload(Map<String, AttributeValue> request) {
        AttributeValue resultPayload = request.get("resultPayload");
        assertNotNull(resultPayload, "resultPayload not set on the persisted request");
        try {
            return objectMapper.readValue(resultPayload.s(), GatewayResponse.class);
        } catch (JsonProcessingException e) {
            throw new AssertionError("Unable to deserialize resultPayload", e);
        }
    }

    protected static String attribute(Map<String, AttributeValue> item, String name) {
        return Optional.ofNullable(item.get(name)).map(AttributeValue::s).orElse(null);
    }

    /**
     * Legge dalla coda di input fino a trovare il messaggio della correlazione indicata,
     * scartando quelli di altre correlazioni.
     */
    protected Optional<PnAddressGatewayEvent.Payload> receiveInputMessage(String correlationId) {
        String queueUrl = sqsAsyncClient.getQueueUrl(request -> request.queueName(INPUT_QUEUE)).join().queueUrl();
        for (int attempt = 0; attempt < 10; attempt++) {
            List<Message> messages = sqsAsyncClient.receiveMessage(ReceiveMessageRequest.builder()
                            .queueUrl(queueUrl)
                            .maxNumberOfMessages(10)
                            .waitTimeSeconds(1)
                            .build())
                    .join()
                    .messages();
            Optional<PnAddressGatewayEvent.Payload> found = Optional.empty();
            for (Message message : messages) {
                PnAddressGatewayEvent.Payload payload = readInputMessage(message.body());
                if (correlationId.equals(payload.getCorrelationId())) {
                    found = Optional.of(payload);
                }
                sqsAsyncClient.deleteMessage(DeleteMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .receiptHandle(message.receiptHandle())
                        .build()).join();
            }
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private PnAddressGatewayEvent.Payload readInputMessage(String messageBody) {
        try {
            return objectMapper.readValue(messageBody, PnAddressGatewayEvent.Payload.class);
        } catch (JsonProcessingException e) {
            throw new AssertionError("Unable to deserialize input queue message", e);
        }
    }

    protected PnNationalRegistriesException anprNotFoundException() {
        return new PnNationalRegistriesException("Not Found", HttpStatus.NOT_FOUND.value(), "Not Found",
                HttpHeaders.EMPTY, "{\"codiceErroreAnomalia\":\"EN122\"}".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8, AnprResponseKO.class);
    }

    protected AddressRegistroImprese registroImpreseAddress(String taxId, String toponimo, String via, String civico, String municipality, String province, String zip) {
        return registroImpreseAddress(taxId, toponimo, via, civico, municipality, province, zip, "IT");
    }

    protected AddressRegistroImprese registroImpreseAddress(String taxId, String toponimo, String via, String civico, String municipality, String province, String zip, String stato) {
        LegalAddress legalAddress = new LegalAddress();
        legalAddress.setToponimo(toponimo);
        legalAddress.setVia(via);
        legalAddress.setnCivico(civico);
        legalAddress.setComune(municipality);
        legalAddress.setProvincia(province);
        legalAddress.setCap(zip);
        legalAddress.setStato(stato);

        AddressRegistroImprese response = new AddressRegistroImprese();
        response.setCf(taxId);
        response.setIndirizzoLocalizzazione(legalAddress);
        return response;
    }

    protected RispostaE002OK anprResponse(String taxId, String species, String street, String civicNumber, String municipality, String province, String zip) {
        return anprResponse(taxId, species, street, civicNumber, null, null, null, null, null, null, null, null, municipality, province, zip);
    }

    protected RispostaE002OK anprResponse(String taxId, String species, String street, String civicNumber,
                                          String civicLetter, String metric, String progSnc, String color,
                                          String scala, String scalaEsterna, String at, String municipalityDetails,
                                          String municipality, String province, String zip) {
        TipoCodiceFiscale codiceFiscale = new TipoCodiceFiscale();
        codiceFiscale.setCodFiscale(taxId);

        TipoGeneralita generalita = new TipoGeneralita();
        generalita.setCodiceFiscale(codiceFiscale);

        TipoToponimo toponimo = new TipoToponimo();
        toponimo.setSpecie(species);
        toponimo.setDenominazioneToponimo(street);

        TipoNumeroCivico numeroCivico = new TipoNumeroCivico();
        numeroCivico.setNumero(civicNumber);
        numeroCivico.setLettera(civicLetter);
        numeroCivico.setMetrico(metric);
        numeroCivico.setProgSNC(progSnc);
        numeroCivico.setColore(color);

        if (scala != null || scalaEsterna != null) {
            TipoCivicoInterno civicoInterno = new TipoCivicoInterno();
            civicoInterno.setScala(scala);
            civicoInterno.setScalaEsterna(scalaEsterna);
            numeroCivico.setCivicoInterno(civicoInterno);
        }

        TipoComune comune = new TipoComune();
        comune.setNomeComune(municipality);
        comune.setSiglaProvinciaIstat(province);

        TipoIndirizzo indirizzo = new TipoIndirizzo();
        indirizzo.setToponimo(toponimo);
        indirizzo.setNumeroCivico(numeroCivico);
        indirizzo.setComune(comune);
        indirizzo.setCap(zip);
        indirizzo.setFrazione(municipalityDetails);

        TipoResidenza residenza = new TipoResidenza();
        residenza.setIndirizzo(indirizzo);
        residenza.setTipoIndirizzo("RESIDENZA");
        residenza.setDataDecorrenzaResidenza("2026-10-10");
        residenza.setPresso(at);

        TipoDatiSoggettiEnte soggetto = new TipoDatiSoggettiEnte();
        soggetto.setGeneralita(generalita);
        soggetto.setResidenza(List.of(residenza));

        TipoListaSoggetti listaSoggetti = new TipoListaSoggetti();
        listaSoggetti.setDatiSoggetto(List.of(soggetto));

        RispostaE002OK response = new RispostaE002OK();
        response.setIdOperazioneANPR("operation-" + UUID.randomUUID());
        response.setListaSoggetti(listaSoggetti);
        return response;
    }

    protected WS23ResponseDto ipaFoundResponse(String email) {
        DataWS23Dto data = new DataWS23Dto();
        data.setCodAmm("cod-amm-1");
        data.setDesAmm("Comune di Test");
        data.setTipo("PA");
        data.setDomicilioDigitale(email);
        return ws23Response(1, List.of(data));
    }

    protected WS23ResponseDto ipaNotFoundResponse() {
        return ws23Response(0, List.of());
    }

    protected WS23ResponseDto ipaTwoResultsResponse() {
        DataWS23Dto first = new DataWS23Dto();
        first.setCodAmm("cod-amm-1");
        first.setDesAmm("Ente 1");
        first.setTipo("PA");
        first.setDomicilioDigitale("first@pec.it");

        DataWS23Dto second = new DataWS23Dto();
        second.setCodAmm("cod-amm-2");
        second.setDesAmm("Ente 2");
        second.setTipo("PA");
        second.setDomicilioDigitale("second@pec.it");
        return ws23Response(2, List.of(first, second));
    }

    protected WS05ResponseDto ipaWs05FoundResponse(String email) {
        DataWS05Dto data = new DataWS05Dto();
        data.setCodAmm("cod-amm-1");
        data.setDesAmm("Ente 1");
        data.setMail1(email);

        WS05ResponseDto response = new WS05ResponseDto();
        response.setResult(ipaResult(1, 0, ""));
        response.setData(data);
        return response;
    }

    protected WS05ResponseDto ipaWs05NotFoundResponse() {
        WS05ResponseDto response = new WS05ResponseDto();
        response.setResult(ipaResult(0, 0, ""));
        return response;
    }

    protected WS23ResponseDto ws23Response(int numItems, List<DataWS23Dto> data) {
        WS23ResponseDto response = new WS23ResponseDto();
        response.setResult(ipaResult(numItems, 0, ""));
        response.setData(data);
        return response;
    }

    protected WS23ResponseDto ws23ErrorResponse(int errorCode, String description) {
        WS23ResponseDto response = new WS23ResponseDto();
        response.setResult(ipaResult(0, errorCode, description));
        response.setData(List.of());
        return response;
    }

    private static ResultDto ipaResult(int numItems, int errorCode, String description) {
        ResultDto result = new ResultDto();
        result.setNumItems(numItems);
        result.setCodErr(errorCode);
        result.setDescErr(description);
        return result;
    }

    protected ResponseRequestDigitalAddress inadResponse(String taxId, List<ElementDigitalAddress> digitalAddresses) {
        ResponseRequestDigitalAddress response = new ResponseRequestDigitalAddress();
        response.setCodiceFiscale(taxId);
        response.setSince(Date.from(Instant.parse("2026-10-10T10:15:30Z")));
        response.setDigitalAddress(digitalAddresses);
        return response;
    }

    protected ElementDigitalAddress inadAddress(String address, String practicedProfession) {
        ElementDigitalAddress digitalAddress = new ElementDigitalAddress();
        digitalAddress.setDigitalAddress(address);
        digitalAddress.setPracticedProfession(practicedProfession);

        UsageInfo usageInfo = new UsageInfo();
        usageInfo.setMotivation(MotivationTermination.CESSAZIONE_UFFICIO);
        usageInfo.setDateEndValidity(Date.from(LocalDate.now().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()));
        digitalAddress.setUsageInfo(usageInfo);
        return digitalAddress;
    }
}
