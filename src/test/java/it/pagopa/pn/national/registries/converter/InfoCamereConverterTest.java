package it.pagopa.pn.national.registries.converter;

import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.BatchSendStatus;
import it.pagopa.pn.national.registries.constant.BatchStatus;
import it.pagopa.pn.national.registries.entity.BatchPolling;
import it.pagopa.pn.national.registries.entity.BatchRequest;
import it.pagopa.pn.national.registries.exceptions.PnNationalRegistriesException;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.*;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.model.CodeSqsDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.model.inipec.IniPecBatchRequest;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.util.CollectionUtils;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class InfoCamereConverterTest {

    private final GatewayUtils gatewayUtils = mock(GatewayUtils.class);
    private final NationalRegistriesConfig nationalRegistriesConfig = mock(NationalRegistriesConfig.class);

    private final InfoCamereConverter infoCamereConverter = new InfoCamereConverter(nationalRegistriesConfig, gatewayUtils);

    @Test
    void testConvertToGetAddressIniPecOKDto() {
        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCf("Cf");
        batchRequest.setCorrelationId("correlationId");
        assertEquals("correlationId", infoCamereConverter.convertToGetAddressIniPecOKDto(batchRequest).getCorrelationId());
    }

    @Test
    void testConvertToGetAddressIniPecOKDtoWithEmptyCorrelationId() {
        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("");
        assertNull(infoCamereConverter.convertToGetAddressIniPecOKDto(batchRequest).getCorrelationId());
    }

    @Test
    void testCreateBatchPollingByBatchIdAndPollingId() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(0.085);
        inipec.setPollingFirstAttemptFixedDelaySeconds(300);
        inipec.setBatchRequestPkSeparator("~");
        when(nationalRegistriesConfig.getBatchRequestTtl()).thenReturn(0);

        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchPolling actualCreateBatchPollingByBatchIdAndPollingIdResult = infoCamereConverter
                .createBatchPollingByBatchIdAndPollingId("batchId", "pollingId", 3);
        assertEquals("batchId", actualCreateBatchPollingByBatchIdAndPollingIdResult.getBatchId());
        assertEquals("NOT_WORKED", actualCreateBatchPollingByBatchIdAndPollingIdResult.getStatus());
        assertEquals("pollingId", actualCreateBatchPollingByBatchIdAndPollingIdResult.getPollingId());
        assertEquals(0, actualCreateBatchPollingByBatchIdAndPollingIdResult.getRetry());
        assertEquals(0, actualCreateBatchPollingByBatchIdAndPollingIdResult.getInProgressRetry());
        assertEquals(3, actualCreateBatchPollingByBatchIdAndPollingIdResult.getBatchSize());
        assertNotNull(actualCreateBatchPollingByBatchIdAndPollingIdResult.getCreatedAt());
        assertNotNull(actualCreateBatchPollingByBatchIdAndPollingIdResult.getFirstAttemptAfter());
    }

    @Test
    void calculateFirstAttemptAfterShouldUseBatchSizeAndFixedDelay() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(1.5);
        inipec.setPollingFirstAttemptFixedDelaySeconds(10);
        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        Instant before = Instant.now().plusSeconds(13).truncatedTo(ChronoUnit.SECONDS);
        Instant result = infoCamereConverter.calculateFirstAttemptAfter(2);
        Instant after = Instant.now().plusSeconds(13).truncatedTo(ChronoUnit.SECONDS);

        assertFalse(result.isBefore(before));
        assertFalse(result.isAfter(after));
    }

    @Test
    void calculateFirstAttemptAfterShouldHandleNullBatchSize() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(1.5);
        inipec.setPollingFirstAttemptFixedDelaySeconds(10);
        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        Instant before = Instant.now().plusSeconds(10).truncatedTo(ChronoUnit.SECONDS);
        Instant result = infoCamereConverter.calculateFirstAttemptAfter(null);
        Instant after = Instant.now().plusSeconds(10).truncatedTo(ChronoUnit.SECONDS);

        assertFalse(result.isBefore(before));
        assertFalse(result.isAfter(after));
    }

    @Test
    void testConvertResponsePecToCodeSqsDtoCfNotFound() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(0.085);
        inipec.setPollingFirstAttemptFixedDelaySeconds(300);
        inipec.setBatchRequestPkSeparator("~");

        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId");
        batchRequest.setCf("cf");

        Pec pec = new Pec();
        pec.setCf("cf");

        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(batchRequest.getCorrelationId(), pec);
        assertEquals("correlationId", codeSqsDto.getCorrelationId());
        assertNull(codeSqsDto.getError());
        assertTrue(CollectionUtils.isEmpty(codeSqsDto.getDigitalAddress()));
    }

    @Test
    void testConvertResponsePecToCodeSqsDto1() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(0.085);
        inipec.setPollingFirstAttemptFixedDelaySeconds(300);
        inipec.setBatchRequestPkSeparator("~");

        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCf("Cf");
        batchRequest.setCorrelationId("correlationId");

        Pec pec = new Pec();
        pec.setCf("Cf");
        pec.setPecImpresa("pecImpresa");
        pec.setPecProfessionista(Collections.emptyList());

        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(batchRequest.getCorrelationId(), pec);
        assertNotNull(codeSqsDto);
        assertNotNull(codeSqsDto.getDigitalAddress());
        assertEquals(1, codeSqsDto.getDigitalAddress().size());
        assertEquals("pecImpresa", codeSqsDto.getDigitalAddress().get(0).getAddress());
    }

    @Test
    void convertResponsePecToCodeSqsDto_shouldPreserveImpresaThenProfessionistiOrdering() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setBatchRequestPkSeparator("~");
        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId~2026-10-10T12:30:00");

        Pec pec = new Pec();
        pec.setPecImpresa("impresa@pec.it");
        PecProfessionista professionista1 = new PecProfessionista();
        professionista1.setPec("professionista1@pec.it");
        PecProfessionista professionista2 = new PecProfessionista();
        professionista2.setPec("professionista2@pec.it");
        pec.setPecProfessionista(List.of(professionista1, professionista2));

        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(batchRequest.getCorrelationId(), pec);

        assertEquals("correlationId", codeSqsDto.getCorrelationId());
        assertEquals(3, codeSqsDto.getDigitalAddress().size());
        assertEquals("impresa@pec.it", codeSqsDto.getDigitalAddress().get(0).getAddress());
        assertEquals("professionista1@pec.it", codeSqsDto.getDigitalAddress().get(1).getAddress());
        assertEquals("professionista2@pec.it", codeSqsDto.getDigitalAddress().get(2).getAddress());
    }

    @Test
    void testConvertResponsePecToCodeSqsDto2() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(0.085);
        inipec.setPollingFirstAttemptFixedDelaySeconds(300);
        inipec.setBatchRequestPkSeparator("~");

        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCf("cf");
        batchRequest.setCorrelationId("correlationId");

        Pec pec = new Pec();
        pec.setCf("altro-cf");

        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(batchRequest.getCorrelationId(), pec);
        assertEquals("correlationId", codeSqsDto.getCorrelationId());
        assertNotNull(codeSqsDto.getDigitalAddress());
        assertTrue(codeSqsDto.getDigitalAddress().isEmpty());
    }

    /**
     * Method under test: {@link InfoCamereConverter#infoCamereResponseToDtoByRequest(InfoCamereLegalRequestBodyDto)}
     */
    @Test
    void testInfoCamereResponseToDtoByRequest() {

        InfoCamereLegalRequestBodyDto infoCamereLegalRequestBodyDto = new InfoCamereLegalRequestBodyDto();
        InfoCamereLegalRequestBodyFilterDto filter = new InfoCamereLegalRequestBodyFilterDto();
        filter.setTaxId("taxId");
        filter.setVatNumber("vatNumber");
        infoCamereLegalRequestBodyDto.filter(filter);

        InfoCamereLegalOKDto actualInfoCamereResponseToDtoByRequestResult = infoCamereConverter.infoCamereResponseToDtoByRequest(infoCamereLegalRequestBodyDto);

        assertEquals("taxId", actualInfoCamereResponseToDtoByRequestResult.getTaxId());
        assertEquals("vatNumber", actualInfoCamereResponseToDtoByRequestResult.getVatNumber());
        assertFalse(actualInfoCamereResponseToDtoByRequestResult.getVerificationResult());
    }


    /**
     * Method under test: {@link InfoCamereConverter#mapToResponseOkByRequest(GetAddressRegistroImpreseRequestBodyDto)}
     */
    @Test
    void testMapToResponseOkByRequest() {

        GetAddressRegistroImpreseRequestBodyDto getAddressRegistroImpreseRequestBodyDto = new GetAddressRegistroImpreseRequestBodyDto();
        TaxIdFilterDto filter = new TaxIdFilterDto();
        filter.setTaxId("taxId");
        getAddressRegistroImpreseRequestBodyDto.filter(filter);

        GetAddressRegistroImpreseOKDto response = infoCamereConverter.mapToResponseOkByRequest(getAddressRegistroImpreseRequestBodyDto);

        assertEquals("taxId", response.getTaxId());
        assertNull(response.getProfessionalAddress());
        assertNotNull(response.getTaxId());
        assertNotNull(response.getDateTimeExtraction());
    }

    /**
     * Method under test: {@link InfoCamereConverter#checkIfResponseIsInfoCamereError(IniPecPollingResponse)}
     */
    @Test
    void testCheckIfResponseIsInfoCamereError() {
        IniPecPollingResponse iniPecPollingResponse = new IniPecPollingResponse();
        iniPecPollingResponse.setAppName("appName");
        assertTrue(infoCamereConverter.checkIfResponseIsInfoCamereError(iniPecPollingResponse));
    }

    @Test
    void testCheckIfResponseIsInfoCamereErrorFalse() {
        IniPecPollingResponse iniPecPollingResponse = new IniPecPollingResponse();
        assertFalse(infoCamereConverter.checkIfResponseIsInfoCamereError(iniPecPollingResponse));
        iniPecPollingResponse.setCode("code");
        assertTrue(infoCamereConverter.checkIfResponseIsInfoCamereError(iniPecPollingResponse));
        iniPecPollingResponse.setCode(null);
        iniPecPollingResponse.setDescription("description");
        assertTrue(infoCamereConverter.checkIfResponseIsInfoCamereError(iniPecPollingResponse));
    }

    @Test
    void testCheckIfResponseIsInfoCamereErrorAddressRegistroImprese() {
        AddressRegistroImprese addressRegistroImprese = new AddressRegistroImprese();
        addressRegistroImprese.setAppName("appName");
        assertTrue(infoCamereConverter.checkIfResponseIsInfoCamereError(addressRegistroImprese));
    }

    @Test
    void testCheckIfResponseIsInfoCamereErrorAddressRegistroImpreseFalse() {
        AddressRegistroImprese addressRegistroImprese = new AddressRegistroImprese();
        assertFalse(infoCamereConverter.checkIfResponseIsInfoCamereError(addressRegistroImprese));
        addressRegistroImprese.setCode("code");
        assertTrue(infoCamereConverter.checkIfResponseIsInfoCamereError(addressRegistroImprese));
    }

    @Test
    void testCheckIfResponseIsInfoCamereErrorInfoCamereVerification() {
        InfoCamereVerification infoCamereVerification = new InfoCamereVerification();
        infoCamereVerification.setAppName("appName");
        assertTrue(infoCamereConverter.checkIfResponseIsInfoCamereError(infoCamereVerification));
    }

    @Test
    void testCheckIfResponseIsInfoCamereErrorInfoCamereVerificationFalse() {
        InfoCamereVerification infoCamereVerification = new InfoCamereVerification();
        assertFalse(infoCamereConverter.checkIfResponseIsInfoCamereError(infoCamereVerification));
        infoCamereVerification.setDescription("description");
        assertTrue(infoCamereConverter.checkIfResponseIsInfoCamereError(infoCamereVerification));
    }

    @Test
    void testConvertIniPecRequestToSqsDto1() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(0.085);
        inipec.setPollingFirstAttemptFixedDelaySeconds(300);
        inipec.setBatchRequestPkSeparator("~");

        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId");
        batchRequest.setCf("cf");
        CodeSqsDto codeSqsDto = infoCamereConverter.convertIniPecRequestToSqsDto(batchRequest, null);
        assertEquals("correlationId", codeSqsDto.getCorrelationId());
        assertNotNull(codeSqsDto.getDigitalAddress());
        assertTrue(codeSqsDto.getDigitalAddress().isEmpty());
    }

    @Test
    void testConvertIniPecRequestToSqsDto2() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setPollingFirstAttemptDelaySecondsPerCf(0.085);
        inipec.setPollingFirstAttemptFixedDelaySeconds(300);
        inipec.setBatchRequestPkSeparator("~");

        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId");
        batchRequest.setCf("cf");
        CodeSqsDto codeSqsDto = infoCamereConverter.convertIniPecRequestToSqsDto(batchRequest, "error");
        assertEquals("correlationId", codeSqsDto.getCorrelationId());
        assertNull(codeSqsDto.getDigitalAddress());
        assertEquals("error", codeSqsDto.getError());
    }

    @Test
    void testMapToResponseOk() {
        LegalAddress legalAddress = new LegalAddress();
        legalAddress.setVia("42 Main St");
        legalAddress.setComune("Municipality");
        legalAddress.setCap("Postal Code");
        legalAddress.setProvincia("Province");
        legalAddress.setVia("Street");
        legalAddress.setnCivico("42");
        legalAddress.setToponimo("Toponym");
        legalAddress.setStato("Italy");

        AddressRegistroImprese addressRegistroImpreseResponse = new AddressRegistroImprese();
        addressRegistroImpreseResponse.setIndirizzoLocalizzazione(legalAddress);
        addressRegistroImpreseResponse.setDataOraEstrazione(OffsetDateTime.now().toString());
        addressRegistroImpreseResponse.setCf("taxId");

        GetAddressRegistroImpreseOKDto actualMapToResponseOkResult = infoCamereConverter
                .mapToResponseOkByResponse(addressRegistroImpreseResponse);

        assertEquals("taxId", actualMapToResponseOkResult.getTaxId());
        assertEquals("Italy", actualMapToResponseOkResult.getProfessionalAddress().getStato());
    }

    @Test
    void testMapToResponseOkWithoutLegalAddress() {
        AddressRegistroImprese addressRegistroImpreseResponse = new AddressRegistroImprese();
        addressRegistroImpreseResponse.setCf("taxId");

        GetAddressRegistroImpreseOKDto actualMapToResponseOkResult = infoCamereConverter
                .mapToResponseOkByResponse(addressRegistroImpreseResponse);

        assertEquals("taxId", actualMapToResponseOkResult.getTaxId());
        assertNotNull(actualMapToResponseOkResult.getProfessionalAddress());
        assertNull(actualMapToResponseOkResult.getProfessionalAddress().getAddress());
    }

    @Test
    void testMapToResponseWith_Toponimo_Via_nCivico_Null() {
        LegalAddress legalAddress = new LegalAddress();
        legalAddress.setVia(null);
        legalAddress.setComune("Municipality");
        legalAddress.setCap("Postal Code");
        legalAddress.setProvincia("Province");
        legalAddress.setnCivico(null);
        legalAddress.setToponimo(null);

        AddressRegistroImprese addressRegistroImpreseResponse = new AddressRegistroImprese();
        addressRegistroImpreseResponse.setIndirizzoLocalizzazione(legalAddress);
        addressRegistroImpreseResponse.setDataOraEstrazione(OffsetDateTime.now().toString());
        addressRegistroImpreseResponse.setCf("taxId");

        GetAddressRegistroImpreseOKDto actualMapToResponseOkResult = infoCamereConverter
                .mapToResponseOkByResponse(addressRegistroImpreseResponse);

        assertEquals("taxId", actualMapToResponseOkResult.getTaxId());
        assertEquals("", actualMapToResponseOkResult.getProfessionalAddress().getAddress());
    }

    @Test
    void testMapToResponseWith_Toponimo_Via_nCivico_VoidString() {
        LegalAddress legalAddress = new LegalAddress();
        legalAddress.setVia("");
        legalAddress.setComune("Municipality");
        legalAddress.setCap("Postal Code");
        legalAddress.setProvincia("Province");
        legalAddress.setnCivico("");
        legalAddress.setToponimo("");

        AddressRegistroImprese addressRegistroImpreseResponse = new AddressRegistroImprese();
        addressRegistroImpreseResponse.setIndirizzoLocalizzazione(legalAddress);
        addressRegistroImpreseResponse.setDataOraEstrazione(OffsetDateTime.now().toString());
        addressRegistroImpreseResponse.setCf("taxId");

        GetAddressRegistroImpreseOKDto actualMapToResponseOkResult = infoCamereConverter
                .mapToResponseOkByResponse(addressRegistroImpreseResponse);

        assertEquals("taxId", actualMapToResponseOkResult.getTaxId());
        assertEquals("", actualMapToResponseOkResult.getProfessionalAddress().getAddress());
    }

    @Test
    void testMapToResponseWithout_nCivico() {
        LegalAddress legalAddress = new LegalAddress();
        legalAddress.setVia("Via");
        legalAddress.setComune("Municipality");
        legalAddress.setCap("Postal Code");
        legalAddress.setProvincia("Province");
        legalAddress.setToponimo("Toponimo");
        legalAddress.setStato("Italy");

        AddressRegistroImprese addressRegistroImpreseResponse = new AddressRegistroImprese();
        addressRegistroImpreseResponse.setIndirizzoLocalizzazione(legalAddress);
        addressRegistroImpreseResponse.setDataOraEstrazione(OffsetDateTime.now().toString());
        addressRegistroImpreseResponse.setCf("taxId");

        GetAddressRegistroImpreseOKDto actualMapToResponseOkResult = infoCamereConverter
                .mapToResponseOkByResponse(addressRegistroImpreseResponse);

        assertEquals("taxId", actualMapToResponseOkResult.getTaxId());
        assertEquals("Toponimo Via", actualMapToResponseOkResult.getProfessionalAddress().getAddress());
        assertEquals("Italy", actualMapToResponseOkResult.getProfessionalAddress().getStato());
    }

    @Test
    void testInfoCamereResponseToDto() {
        InfoCamereVerification infoCamereVerificationResponse = new InfoCamereVerification();
        infoCamereVerificationResponse.setEsitoVerifica("OK");
        infoCamereVerificationResponse.setCfImpresa("vatNumber");
        infoCamereVerificationResponse.setCfPersona("taxId");

        InfoCamereLegalOKDto actualResult = infoCamereConverter
                .infoCamereResponseToDtoByResponse(infoCamereVerificationResponse);

        assertEquals("taxId", actualResult.getTaxId());
        assertEquals("vatNumber", actualResult.getVatNumber());
        assertEquals(true, actualResult.getVerificationResult());
    }

    @Test
    void testInfoCamereResponseToDtoWithKoVerification() {
        InfoCamereVerification infoCamereVerificationResponse = new InfoCamereVerification();
        infoCamereVerificationResponse.setEsitoVerifica("KO");
        infoCamereVerificationResponse.setCfImpresa("vatNumber");
        infoCamereVerificationResponse.setCfPersona("taxId");

        InfoCamereLegalOKDto actualResult = infoCamereConverter
                .infoCamereResponseToDtoByResponse(infoCamereVerificationResponse);

        assertEquals("taxId", actualResult.getTaxId());
        assertEquals("vatNumber", actualResult.getVatNumber());
        assertEquals(false, actualResult.getVerificationResult());
    }

    @Test
    void mapToResponseOkByResponse() {
        InfoCamereLegalInstituionsResponse response = new InfoCamereLegalInstituionsResponse();
        response.setCfPersona("taxId");
        InfoCamereInstitution businessDto = new InfoCamereInstitution();
        businessDto.setCfImpresa("businessTaxId");
        businessDto.setDenominazione("businessName");
        response.setElencoImpreseRappresentate(List.of(businessDto));
        response.setDataOraEstrazione(OffsetDateTime.now().toString());

        InfoCamereLegalInstitutionsOKDto actualResult = infoCamereConverter
                .mapToResponseOkByResponse(response);

        assertEquals("taxId", actualResult.getLegalTaxId());
        assertEquals(1, actualResult.getBusinessList().size());
        assertEquals("businessTaxId", actualResult.getBusinessList().get(0).getBusinessTaxId());
        assertEquals("businessName", actualResult.getBusinessList().get(0).getBusinessName());
    }

    /**
     * N17 - tutte le imprese rappresentate devono essere mantenute con CF e denominazioni distinti.
     */
    @Test
    void mapToResponseOkByResponseShouldPreserveMultipleDistinctBusinesses() {
        InfoCamereLegalInstituionsResponse response = new InfoCamereLegalInstituionsResponse();
        response.setCfPersona("legalTaxId");
        response.setDataOraEstrazione(OffsetDateTime.now().toString());
        InfoCamereInstitution first = new InfoCamereInstitution();
        first.setCfImpresa("11111111111");
        first.setDenominazione("Impresa Uno");
        InfoCamereInstitution second = new InfoCamereInstitution();
        second.setCfImpresa("22222222222");
        second.setDenominazione("Impresa Due");
        response.setElencoImpreseRappresentate(List.of(first, second));

        InfoCamereLegalInstitutionsOKDto result = infoCamereConverter.mapToResponseOkByResponse(response);

        assertEquals("legalTaxId", result.getLegalTaxId());
        assertEquals(2, result.getBusinessList().size());
        assertEquals("11111111111", result.getBusinessList().get(0).getBusinessTaxId());
        assertEquals("Impresa Uno", result.getBusinessList().get(0).getBusinessName());
        assertEquals("22222222222", result.getBusinessList().get(1).getBusinessTaxId());
        assertEquals("Impresa Due", result.getBusinessList().get(1).getBusinessName());
    }


    @Test
    void mapToResponseOkByResponse2() {
        InfoCamereLegalInstituionsResponse response = new InfoCamereLegalInstituionsResponse();
        response.setCfPersona("taxId");
        response.setDataOraEstrazione(OffsetDateTime.now().toString());

        InfoCamereLegalInstitutionsOKDto actualResult = infoCamereConverter
                .mapToResponseOkByResponse(response);

        assertEquals("taxId", actualResult.getLegalTaxId());
        assertEquals(0, actualResult.getBusinessList().size());
    }

    @Test
    void testBuildErrorBatchRequest() {
        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId~1");
        batchRequest.setCf("cf");

        LocalDateTime now = LocalDateTime.now();
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setBatchRequestPkSeparator("~");
        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);
        when(gatewayUtils.convertCodeSqsDtoToString(any(CodeSqsDto.class)))
                .thenReturn("serialized-message");

        StepVerifier.create(
                        infoCamereConverter.buildErrorBatchRequest(
                                BatchStatus.NOT_WORKED,
                                "error",
                                batchRequest,
                                now
                        )
                )
                .assertNext(result -> {
                    assertSame(batchRequest, result);
                    assertEquals("serialized-message", result.getMessage());
                    assertEquals(GatewayDownstreamService.INIPEC.name(), result.getEservice());
                    assertEquals(BatchStatus.NOT_WORKED.getValue(), result.getStatus());
                    assertEquals(BatchSendStatus.NOT_SENT.getValue(), result.getSendStatus());
                    assertEquals(now, result.getLastReserved());
                })
                .verifyComplete();

        verify(gatewayUtils).convertCodeSqsDtoToString(
                argThat(dto ->
                        "correlationId".equals(dto.getCorrelationId())
                                && "error".equals(dto.getError())
                                && GatewayDownstreamService.INIPEC.name().equals(dto.getRegistry())
                )
        );
    }

    @Test
    void testUpdateBatchRequestFields() {
        BatchRequest batchRequest = new BatchRequest();
        CodeSqsDto codeSqsDto = new CodeSqsDto();
        LocalDateTime now = LocalDateTime.now();

        when(gatewayUtils.convertCodeSqsDtoToString(codeSqsDto))
                .thenReturn("serialized-message");

        StepVerifier.create(
                        infoCamereConverter.updateBatchRequestFields(
                                batchRequest,
                                BatchStatus.WORKED,
                                now,
                                codeSqsDto
                        )
                )
                .assertNext(result -> {
                    assertSame(batchRequest, result);
                    assertEquals("serialized-message", result.getMessage());
                    assertEquals(GatewayDownstreamService.INIPEC.name(), result.getEservice());
                    assertEquals(BatchStatus.WORKED.getValue(), result.getStatus());
                    assertEquals(BatchSendStatus.NOT_SENT.getValue(), result.getSendStatus());
                    assertEquals(now, result.getLastReserved());
                })
                .verifyComplete();
    }

    //in questo metodo le pec non valide non vengono scartate, saranno scartate dal flusso successivamente
    @Test
    void convertResponsePecToCodeSqsDto_shouldMapImpresaAndProfessionistaSeparatelyAndDiscardInvalidEmails() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setBatchRequestPkSeparator("~");
        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId~2026-10-10T12:30:00");

        Pec pec = new Pec();
        pec.setPecImpresa("impresa@pec.it");
        pec.setPecProfessionista(List.of(
                buildProfessionista("professionista@pec.it"),
                buildProfessionista("not-an-email"),
                buildProfessionista("second@pec.it")
        ));

        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(batchRequest.getCorrelationId(), pec);

        assertEquals(4, codeSqsDto.getDigitalAddress().size());
        assertEquals("impresa@pec.it", codeSqsDto.getDigitalAddress().get(0).getAddress());
        assertEquals("IMPRESA", codeSqsDto.getDigitalAddress().get(0).getRecipient());
        assertEquals("professionista@pec.it", codeSqsDto.getDigitalAddress().get(1).getAddress());
        assertEquals("PROFESSIONISTA", codeSqsDto.getDigitalAddress().get(1).getRecipient());
        assertEquals("not-an-email", codeSqsDto.getDigitalAddress().get(2).getAddress());
        assertEquals("PROFESSIONISTA", codeSqsDto.getDigitalAddress().get(2).getRecipient());
        assertEquals("second@pec.it", codeSqsDto.getDigitalAddress().get(3).getAddress());
        assertEquals("PROFESSIONISTA", codeSqsDto.getDigitalAddress().get(3).getRecipient());
    }

    @Test
    void convertResponsePecToCodeSqsDto_shouldReturnOnlyProfessionistiWhenImpresaIsMissing() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setBatchRequestPkSeparator("~");
        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId~2026-10-10T12:30:00");

        Pec pec = new Pec();
        pec.setPecProfessionista(List.of(
                buildProfessionista("prof1@pec.it"),
                buildProfessionista("prof2@pec.it")
        ));

        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(batchRequest.getCorrelationId(), pec);

        assertEquals(2, codeSqsDto.getDigitalAddress().size());
        assertEquals("PROFESSIONISTA", codeSqsDto.getDigitalAddress().get(0).getRecipient());
        assertEquals("PROFESSIONISTA", codeSqsDto.getDigitalAddress().get(1).getRecipient());
    }

    @Test
    void convertResponsePecToCodeSqsDto_shouldReturnOnlyImpresaWhenProfessionistiAreAbsent() {
        NationalRegistriesConfig.Inipec inipec = new NationalRegistriesConfig.Inipec();
        inipec.setBatchRequestPkSeparator("~");
        when(nationalRegistriesConfig.getInipec()).thenReturn(inipec);

        BatchRequest batchRequest = new BatchRequest();
        batchRequest.setCorrelationId("correlationId~2026-10-10T12:30:00");

        Pec pec = new Pec();
        pec.setPecImpresa("impresa@pec.it");
        pec.setPecProfessionista(Collections.emptyList());

        CodeSqsDto codeSqsDto = infoCamereConverter.convertResponsePecToCodeSqsDto(batchRequest.getCorrelationId(), pec);

        assertEquals(1, codeSqsDto.getDigitalAddress().size());
        assertEquals("IMPRESA", codeSqsDto.getDigitalAddress().get(0).getRecipient());
    }

    @Test
    void isPollingResponseNotReadyShouldReturnTrueForNotFoundAndInProgressMessage() {
        PnNationalRegistriesException exception = mock(PnNationalRegistriesException.class);
        when(exception.getStatusCode()).thenReturn(HttpStatus.NOT_FOUND);
        when(exception.getMessage()).thenReturn("Error - List PEC in progress - retry");

        assertTrue(infoCamereConverter.isPollingResponseNotReady(exception));
    }

    @Test
    void isPollingResponseNotReadyShouldReturnFalseForDifferentStatus() {
        PnNationalRegistriesException exception = mock(PnNationalRegistriesException.class);
        when(exception.getStatusCode()).thenReturn(HttpStatus.BAD_REQUEST);

        assertFalse(infoCamereConverter.isPollingResponseNotReady(exception));
    }

    @Test
    void isPollingResponseNotReadyShouldReturnFalseForDifferentMessage() {
        PnNationalRegistriesException exception = mock(PnNationalRegistriesException.class);
        when(exception.getStatusCode()).thenReturn(HttpStatus.NOT_FOUND);
        when(exception.getMessage()).thenReturn("Generic error");

        assertFalse(infoCamereConverter.isPollingResponseNotReady(exception));
    }

    @Test
    void isPollingResponseNotReadyShouldReturnFalseForNullMessage() {
        PnNationalRegistriesException exception = mock(PnNationalRegistriesException.class);
        when(exception.getStatusCode()).thenReturn(HttpStatus.NOT_FOUND);
        when(exception.getMessage()).thenReturn(null);

        assertFalse(infoCamereConverter.isPollingResponseNotReady(exception));
    }

    @Test
    void isPollingResponseNotReadyShouldReturnFalseForGenericException() {
        assertFalse(infoCamereConverter.isPollingResponseNotReady(new RuntimeException("List PEC in progress")));
    }

    @Test
    void createIniPecRequestShouldMapCfList() {
        List<String> cfList = List.of("CF1", "CF2");

        IniPecBatchRequest result = infoCamereConverter.createIniPecRequest(cfList);

        assertNotNull(result);
        assertNotNull(result.getElencoCf());
        assertEquals(2, result.getElencoCf().size());
        assertEquals("CF1", result.getElencoCf().get(0).getCf());
        assertEquals("CF2", result.getElencoCf().get(1).getCf());
        assertNotNull(result.getDataOraRichiesta());
    }

    @SuppressWarnings("removal")
    @Test
    void retrieveBatchRequestPecShouldFindCfIgnoringCase() {
        Pec first = new Pec();
        first.setCf("CF1");
        Pec second = new Pec();
        second.setCf("cf2");
        IniPecPollingResponse response = new IniPecPollingResponse();
        response.setElencoPec(List.of(first, second));

        Pec result = infoCamereConverter.retrieveBatchRequestPec("CF2", response);

        assertSame(second, result);
    }

    @SuppressWarnings("removal")
    @Test
    void retrieveBatchRequestPecShouldReturnNullWhenCfIsNotFound() {
        Pec pec = new Pec();
        pec.setCf("CF1");
        IniPecPollingResponse response = new IniPecPollingResponse();
        response.setElencoPec(List.of(pec));

        Pec result = infoCamereConverter.retrieveBatchRequestPec("CF2", response);

        assertNull(result);
    }

    @SuppressWarnings("removal")
    @Test
    void retrieveBatchRequestPecShouldIgnorePecWithoutCf() {
        Pec withoutCf = new Pec();
        Pec valid = new Pec();
        valid.setCf("CF1");
        IniPecPollingResponse response = new IniPecPollingResponse();
        response.setElencoPec(List.of(withoutCf, valid));

        Pec result = infoCamereConverter.retrieveBatchRequestPec("CF1", response);

        assertSame(valid, result);
    }

    @Test
    void retrievePecShouldReturnPecIgnoringRequestCfCase() {
        Pec pec = new Pec();
        pec.setCf("CF1");
        Map<String, Pec> pecByTaxId = Map.of("CF1", pec);

        Pec result = infoCamereConverter.retrievePec("cf1", pecByTaxId);

        assertSame(pec, result);
    }

    @Test
    void retrievePecShouldReturnNullForBlankRequestCf() {
        assertNull(infoCamereConverter.retrievePec(null, Collections.emptyMap()));
        assertNull(infoCamereConverter.retrievePec("", Collections.emptyMap()));
        assertNull(infoCamereConverter.retrievePec(" ", Collections.emptyMap()));
    }

    @Test
    void retrievePecShouldReturnNullWhenTaxIdIsMissing() {
        assertNull(infoCamereConverter.retrievePec("CF1", Collections.emptyMap()));
    }

    @Test
    void mapPecByTaxIdShouldReturnEmptyMapForNullResponse() {
        assertTrue(infoCamereConverter.mapPecByTaxId(null).isEmpty());
    }

    @Test
    void mapPecByTaxIdShouldReturnEmptyMapForNullList() {
        IniPecPollingResponse response = new IniPecPollingResponse();

        assertTrue(infoCamereConverter.mapPecByTaxId(response).isEmpty());
    }

    @Test
    void mapPecByTaxIdShouldMapByUpperCaseCfAndKeepFirstDuplicate() {
        Pec first = new Pec();
        first.setCf("abc");
        first.setPecImpresa("first@pec.it");
        Pec duplicate = new Pec();
        duplicate.setCf("ABC");
        duplicate.setPecImpresa("second@pec.it");
        Pec other = new Pec();
        other.setCf("def");
        Pec withoutCf = new Pec();
        IniPecPollingResponse response = new IniPecPollingResponse();
        response.setElencoPec(List.of(first, duplicate, other, withoutCf));

        Map<String, Pec> result = infoCamereConverter.mapPecByTaxId(response);

        assertEquals(2, result.size());
        assertSame(first, result.get("ABC"));
        assertSame(other, result.get("DEF"));
    }

    private PecProfessionista buildProfessionista(String pec) {
        PecProfessionista professionista = new PecProfessionista();
        professionista.setPec(pec);
        return professionista;
    }
}