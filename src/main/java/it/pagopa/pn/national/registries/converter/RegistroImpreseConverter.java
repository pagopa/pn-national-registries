package it.pagopa.pn.national.registries.converter;

import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.AddressRegistroImprese;
import it.pagopa.pn.national.registries.generated.openapi.msclient.infocamere.v1.dto.LegalAddress;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressRegistroImpreseOKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressRegistroImpreseOKProfessionalAddressDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.PhysicalAddressResponseDto;
import it.pagopa.pn.national.registries.model.gateway.GatewayDownstreamService;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;

@Slf4j
public class RegistroImpreseConverter {

    public static GetAddressRegistroImpreseOKDto convertToGetResponse(AddressRegistroImprese response) {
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

    public static PhysicalAddressDto toPhysicalAddress(AddressRegistroImprese addressDto) {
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

    private static GetAddressRegistroImpreseOKProfessionalAddressDto convertToProfessionalAddressDto(AddressRegistroImprese response) {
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
}
