package it.pagopa.pn.national.registries.service;

import it.pagopa.pn.national.registries.client.infocamere.InfoCamereClient;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.constant.DomicileType;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.LegalAddress;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.*;
import it.pagopa.pn.national.registries.middleware.queue.consumer.event.PnAddressGatewayEvent;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.repository.NationalRegistriesRequestsRepository;
import it.pagopa.pn.national.registries.utils.AddressRegistryUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;

import static it.pagopa.pn.national.registries.constant.RecipientType.PG;
import static it.pagopa.pn.national.registries.constant.RequestStatusEnum.WORKED;
import static it.pagopa.pn.national.registries.converter.GatewayConverter.constructNationalRegistriesRequest;
import static it.pagopa.pn.national.registries.utils.AddressRegistryUtils.handleRegistryError;
import static it.pagopa.pn.national.registries.utils.MetricUtils.logCfRequestedMetric;

@Service
@RequiredArgsConstructor
@CustomLog
public class RegistroImpreseAddressRegistry implements AddressRegistry {

    private final InfoCamereClient infoCamereClient;
    private final NationalRegistriesRequestsRepository requestsRepository;
    private final NationalRegistriesConfig nationalRegistriesConfig;
    private final AddressRegistryUtils addressRegistryUtils;

    @Override
    public GatewayDownstreamService registry() {
        return GatewayDownstreamService.REGISTRO_IMPRESE;
    }

    @Override
    public DomicileType addressType() {
        return DomicileType.PHYSICAL;
    }

    @Override
    public Mono<Void> submit(PnAddressGatewayEvent.Payload payload, GatewayDownstreamService nextRegistry) {
        NationalRegistriesRequest entity = constructNationalRegistriesRequest(payload, registry(), nextRegistry, WORKED, nationalRegistriesConfig.getBatchRequestTtl());
        return processAddress(payload.getTaxId(), payload.getCorrelationId(), entity)
                .onErrorResume(error -> handleRegistryError(error, payload, registry(), nextRegistry, nationalRegistriesConfig.getBatchRequestTtl()))
                .flatMap(requestsRepository::putRequest)
                .then();
    }

    private Mono<NationalRegistriesRequest> processAddress(String taxId, String correlationId, NationalRegistriesRequest entity) {
        return retrieveAddress(taxId, entity)
                .map(response -> addressRegistryUtils.toCodeSqsDto(
                        correlationId,
                        registry(),
                        addressType(),
                        toPhysicalAddress(response),
                        null))
                .doOnNext(codeSqsDto -> addressRegistryUtils.processGatewayResponse(correlationId, entity, PG, codeSqsDto))
                .doOnNext(result -> log.info("Retrieved physical address from Registro Imprese for correlationId: {}", correlationId))
                .doOnError(e -> addressRegistryUtils.logEServiceError(e, "Can not retrieve physical address from Registro Imprese: {}"))
                .thenReturn(entity);
    }


    public Mono<AddressRegistroImprese> retrieveAddress(String taxId, NationalRegistriesRequest entity) {
        return infoCamereClient.getLegalAddress(taxId)
                .doOnError(throwable -> log.info("Failed to get Legal Address"))
                .doOnNext(response -> {
                    if (Objects.nonNull(entity)) {
                        entity.setOriginalResponse(addressRegistryUtils.convertToString(response));
                    }
                })
                .doOnNext(RegistroImpreseAddressRegistry::checkIfResponseIsInfoCamereError)
                .doOnNext(response -> logCfRequestedMetric(Objects.nonNull(entity) ? entity.getCorrelationId() : null, registry(), 1));
    }

    public GetAddressRegistroImpreseOKDto convertToGetResponse(AddressRegistroImprese response) {
        GetAddressRegistroImpreseOKDto getAddressRegistroImpreseOKDto = new GetAddressRegistroImpreseOKDto();
        getAddressRegistroImpreseOKDto.setDateTimeExtraction(new Date());
        if (Objects.nonNull(response)) {
            getAddressRegistroImpreseOKDto.setTaxId(response.getCf());
            getAddressRegistroImpreseOKDto.setProfessionalAddress(convertToProfessionalAddressDto(response));
        }
        return getAddressRegistroImpreseOKDto;
    }

    public static PhysicalAddressResponseDto convertRegImprResponseToInternalRecipientAddress(AddressRegistroImprese response, String correlationId, Integer recIndex) {
        PhysicalAddressResponseDto addressInfo = new PhysicalAddressResponseDto();
        if (response != null && response.getIndirizzoLocalizzazione() != null) {
            addressInfo.setPhysicalAddress(toPhysicalAddress(response));
        } else {
            log.info("correlationId: {} - InfoCamere sede legale - indirizzo non presente", correlationId);
            // il physicalAddress rimane null, sarà compito di chi serializzerà il JSON occuparsi d'includere il campo
        }
        addressInfo.setRecIndex(recIndex);
        addressInfo.setRegistry(GatewayDownstreamService.REGISTRO_IMPRESE.name());
        return addressInfo;
    }

    private GetAddressRegistroImpreseOKProfessionalAddressDto convertToProfessionalAddressDto(AddressRegistroImprese response) {
        GetAddressRegistroImpreseOKProfessionalAddressDto dto = new GetAddressRegistroImpreseOKProfessionalAddressDto();
        LegalAddress address = response.getIndirizzoLocalizzazione();
        if (Objects.nonNull(address)) {
            dto.setAddress(formatStreetAddress(address));
            dto.setMunicipality(address.getComune());
            dto.setProvince(address.getProvincia());
            dto.setZip(address.getCap());
            dto.setDescription(address.getVia());
            dto.setStato(address.getStato());
        }
        return dto;
    }

    private static PhysicalAddressDto toPhysicalAddress(AddressRegistroImprese addressDto) {
        if (addressDto != null && addressDto.getIndirizzoLocalizzazione() != null) {
            LegalAddress legalAddress = addressDto.getIndirizzoLocalizzazione();
            PhysicalAddressDto physicalAddress = new PhysicalAddressDto();
            physicalAddress.setProvince(legalAddress.getProvincia());
            physicalAddress.setAddress(formatStreetAddress(legalAddress));
            physicalAddress.setMunicipality(legalAddress.getComune());
            physicalAddress.setZip(legalAddress.getCap());
            physicalAddress.setForeignState(legalAddress.getStato());
            return physicalAddress;
        }
        return null;
    }

    private static String formatStreetAddress(LegalAddress address) {
        List<String> addressFields = new ArrayList<>();
        if (address.getToponimo() != null && !address.getToponimo().isEmpty()) {
            addressFields.add(address.getToponimo());
        }
        if (address.getVia() != null && !address.getVia().isEmpty()) {
            addressFields.add(address.getVia());
        }
        if (address.getnCivico() != null && !address.getnCivico().isEmpty()) {
            addressFields.add(address.getnCivico());
        }
        return String.join(" ", addressFields);
    }

    public static void checkIfResponseIsInfoCamereError(AddressRegistroImprese response) {
        boolean isError = org.springframework.util.StringUtils.hasText(response.getCode())
                || org.springframework.util.StringUtils.hasText(response.getDescription())
                || response.getTimestamp() != null
                || org.springframework.util.StringUtils.hasText(response.getAppName());
        if (isError) {
            log.info("Failed to get Legal Address with error : {}", response.getDescription());
        }
    }
}