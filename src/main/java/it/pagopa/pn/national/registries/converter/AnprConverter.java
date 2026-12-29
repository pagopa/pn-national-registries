package it.pagopa.pn.national.registries.converter;


import it.pagopa.pn.national.registries.config.AddressModeEnum;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.entity.NationalRegistriesRequest;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RichiestaE002;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.RispostaE002OK;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoCriteriRicercaE002;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoDatiRichiestaE002;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPROKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressResponseDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.ResidentialAddressDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import it.pagopa.pn.national.registries.service.AnprAddressStrategy;
import it.pagopa.pn.national.registries.utils.AddressRegistryUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Component
public class AnprConverter {

    private static final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final String DATE_PATTERN = "yyyy-MM-dd";
    private final Map<String, AnprAddressStrategy> strategies;
    private final NationalRegistriesConfig configs;
    private final AddressRegistryUtils addressRegistryUtils;

    @Autowired
    public AnprConverter(List<AnprAddressStrategy> strategyList, NationalRegistriesConfig configs, AddressRegistryUtils addressRegistryUtils) {
        this.configs = configs;
        strategies = strategyList.stream().collect(Collectors.toMap(AnprAddressStrategy::getStrategyName, strategy -> strategy));
        this.addressRegistryUtils = addressRegistryUtils;
    }

    public GetAddressANPROKDto convertToGetAddressANPROK(RispostaE002OK rispostaE002OK, String cf, NationalRegistriesRequest entity) {
        GetAddressANPROKDto response = new GetAddressANPROKDto();
        if (rispostaE002OK != null) {
            response.setClientOperationId(rispostaE002OK.getIdOperazioneANPR());
        }
        if (rispostaE002OK != null && rispostaE002OK.getListaSoggetti() != null
                && rispostaE002OK.getListaSoggetti().getDatiSoggetto() != null) {
            response.setResidentialAddresses(rispostaE002OK.getListaSoggetti().getDatiSoggetto().stream()
                    .filter(soggetto -> soggetto.getResidenza() != null
                            && soggetto.getGeneralita() != null
                            && soggetto.getGeneralita().getCodiceFiscale() != null
                            && soggetto.getGeneralita().getCodiceFiscale().getCodFiscale() != null
                            && soggetto.getGeneralita().getCodiceFiscale().getCodFiscale().equalsIgnoreCase(cf))
                    .flatMap(soggetto -> soggetto.getResidenza().stream())
                    .max(Comparator.comparing(r -> parseStringToDate(r.getDataDecorrenzaResidenza())))
                    .map(tipoResidenza -> {
                        addressRegistryUtils.convertAndSetOriginalResponse(entity, tipoResidenza);
                        return convertResidence(tipoResidenza);
                    })
                    .map(List::of)
                    .orElse(null));
        }
        return response;
    }

    private ResidentialAddressDto convertResidence(it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoResidenza tipoResidenza) {
        ResidentialAddressDto innerDto = new ResidentialAddressDto();
        innerDto.setAt(tipoResidenza.getPresso());
        innerDto.setDescription(tipoResidenza.getTipoIndirizzo());
        if (tipoResidenza.getIndirizzo() != null) {
            mapToResidence(tipoResidenza.getIndirizzo(), innerDto);
            if (tipoResidenza.getLocalitaEstera() != null && tipoResidenza.getLocalitaEstera().getIndirizzoEstero() != null
                    && tipoResidenza.getLocalitaEstera().getIndirizzoEstero().getLocalita() != null) {
                innerDto.setForeignState(tipoResidenza.getLocalitaEstera().getIndirizzoEstero().getLocalita().getDescrizioneStato());
            }

        } else if (tipoResidenza.getLocalitaEstera() != null) {
            mapToForeignResidence(tipoResidenza.getLocalitaEstera(), innerDto);
        }
        return innerDto;
    }

    private void mapToResidence(it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoIndirizzo indirizzo, ResidentialAddressDto innerDto) {
        AnprAddressStrategy strategy = getAnprAddressStrategy();

        innerDto.setAddressDetail(strategy.createAddressDetail(indirizzo));
        innerDto.setAddress(strategy.createAddress(indirizzo));
        innerDto.setZip(indirizzo.getCap());
        innerDto.setMunicipalityDetails(indirizzo.getFrazione());

        if (indirizzo.getComune() != null) {
            innerDto.setMunicipality(indirizzo.getComune().getNomeComune());
            innerDto.setProvince(indirizzo.getComune().getSiglaProvinciaIstat());
        }
    }

    private AnprAddressStrategy getAnprAddressStrategy() {
        AnprAddressStrategy strategy;
        try {
            strategy = strategies.get(configs.getAnpr().getAddressCompositionMode());
            if (Objects.isNull(strategy)) {
                log.error("Mode not recognised, defaulting to {}", AddressModeEnum.OLD.name());
                strategy = strategies.get(AddressModeEnum.OLD.name());
            }
        } catch (Exception e) {
            log.error(e.getMessage());
            strategy = strategies.get(AddressModeEnum.OLD.name());
        }
        return strategy;
    }

    private void mapToForeignResidence(it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoLocalitaEstera1 localitaEstera, ResidentialAddressDto innerDto) {
        if (localitaEstera.getIndirizzoEstero() != null) {
            innerDto.setZip(localitaEstera.getIndirizzoEstero().getCap());
            if (localitaEstera.getIndirizzoEstero().getToponimo() != null) {
                innerDto.setAddress(createForeignAddressString(localitaEstera.getIndirizzoEstero().getToponimo()));
            }
        }
        if (localitaEstera.getIndirizzoEstero() != null
                && localitaEstera.getIndirizzoEstero().getLocalita() != null) {
            innerDto.setForeignState(localitaEstera.getIndirizzoEstero().getLocalita().getDescrizioneStato());
            innerDto.setMunicipality(localitaEstera.getIndirizzoEstero().getLocalita().getDescrizioneLocalita());
            innerDto.setProvince(localitaEstera.getIndirizzoEstero().getLocalita().getProvinciaContea());
        }
    }

    private String createForeignAddressString(it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.TipoToponimoEstero toponimo) {
        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append(toponimo.getDenominazione());
        if(StringUtils.hasText(toponimo.getNumeroCivico())){
            stringBuilder.append(" ");
            stringBuilder.append(toponimo.getNumeroCivico());
        }
        return stringBuilder.toString();
    }

    private LocalDate parseStringToDate(String str) {
        if (str == null) {
            log.warn("can not parse a null date");
            return LocalDate.EPOCH;
        }
        try {
            return LocalDate.parse(str, formatter);
        } catch (DateTimeParseException e) {
            log.warn("can not parse date {}", str, e);
            return LocalDate.EPOCH;
        }
    }

    public RichiestaE002 constructE002RequestDto(String taxId, String correlationId, Date referenceRequestDate, Long s) {
        RichiestaE002 richiesta = new RichiestaE002();
        richiesta.setIdOperazioneClient(s.toString());
        TipoCriteriRicercaE002 criteriRicercaE002 = new TipoCriteriRicercaE002();
        criteriRicercaE002.setCodiceFiscale(taxId);
        richiesta.setCriteriRicerca(criteriRicercaE002);

        TipoDatiRichiestaE002 datiRichiestaE002 = new TipoDatiRichiestaE002();
        datiRichiestaE002.setDataRiferimentoRichiesta(DateTimeFormatter.ofPattern(DATE_PATTERN)
                .withZone(ZoneId.systemDefault())
                .format(referenceRequestDate.toInstant()));
        datiRichiestaE002.setMotivoRichiesta(correlationId);
        datiRichiestaE002.setCasoUso("C001");

        richiesta.setDatiRichiesta(datiRichiestaE002);
        return richiesta;
    }

    public PhysicalAddressResponseDto convertAnprResponseToInternalRecipientAddress(GetAddressANPROKDto response, String correlationId, Integer recIndex) {
        PhysicalAddressResponseDto addressResponseDto = new PhysicalAddressResponseDto();
        if (response != null && !CollectionUtils.isEmpty(response.getResidentialAddresses())) {
            addressResponseDto.setPhysicalAddress(convertAnprToPhysicalAddress(response.getResidentialAddresses().getFirst()));
        } else {
            log.info("correlationId: {} recIndex: {} - ANPR - indirizzi non presenti", correlationId, recIndex);
            // il physicalAddress rimane null, sarà compito di chi serializzerà il JSON occuparsi d'includere il campo
        }
        addressResponseDto.setRecIndex(recIndex);
        addressResponseDto.setRegistry(GatewayDownstreamService.ANPR.name());
        return addressResponseDto;
    }

    private PhysicalAddressDto convertAnprToPhysicalAddress(ResidentialAddressDto residenceDto) {
        PhysicalAddressDto physicalAddress = new PhysicalAddressDto();
        physicalAddress.setAddress(residenceDto.getAddress());
        physicalAddress.setAddressDetails(residenceDto.getAddressDetail());
        physicalAddress.setAt(residenceDto.getAt());
        physicalAddress.setZip(residenceDto.getZip());
        physicalAddress.setMunicipality(residenceDto.getMunicipality());
        physicalAddress.setProvince(residenceDto.getProvince());
        physicalAddress.setForeignState(residenceDto.getForeignState());
        physicalAddress.setMunicipalityDetails(residenceDto.getMunicipalityDetails());
        physicalAddress.setMunicipality(residenceDto.getMunicipality());
        return physicalAddress;
    }

    public PhysicalAddressDto convertAnprToPhysicalAddress(GetAddressANPROKDto anprResponse) {
        if (anprResponse != null && !CollectionUtils.isEmpty(anprResponse.getResidentialAddresses())) {
            ResidentialAddressDto residenceDto = anprResponse.getResidentialAddresses().getFirst();
            PhysicalAddressDto physicalAddress = new PhysicalAddressDto();
            physicalAddress.setAddress(residenceDto.getAddress());
            physicalAddress.setAddressDetails(residenceDto.getAddressDetail());
            physicalAddress.setAt(residenceDto.getAt());
            physicalAddress.setZip(residenceDto.getZip());
            physicalAddress.setProvince(residenceDto.getProvince());
            physicalAddress.setForeignState(residenceDto.getForeignState());
            physicalAddress.setMunicipalityDetails(residenceDto.getMunicipalityDetails());
            physicalAddress.setMunicipality(residenceDto.getMunicipality());
            return physicalAddress;
        }
        return null;
    }
}
