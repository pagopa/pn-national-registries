package it.pagopa.pn.national.registries.exceptions;

import it.pagopa.pn.commons.exceptions.PnExceptionsCodes;

public class PnNationalRegistriesExceptionCodes extends PnExceptionsCodes {

    public static final String ERROR_CODE_CLIENTASSERTION = "PN_NATIONAL_REGISTRIES_CLIENTASSERTION";
    public static final String ERROR_CODE_ANPR = "PN_NATIONAL_REGISTRIES_ADDRESS_ANPR";
    public static final String ERROR_CODE_CHECK_CF = "PN_NATIONAL_REGISTRIES_CHECK_CF";
    public static final String ERROR_CODE_ADE = "PN_NATIONAL_REGISTRIES_ADE";
    public static final String ERROR_CODE_INFOCAMERE = "PN_NATIONAL_REGISTRIES_INFOCAMERE";
    public static final String ERROR_CODE_INIPEC = "PN_NATIONAL_REGISTRIES_INFOCAMERE_INI_PEC";
    public static final String ERROR_CODE_IPA = "PN_NATIONAL_REGISTRIES_IPA";

    public static final String ERROR_CODE_SECRET_MANAGER = "PN_NATIONAL_REGISTRIES_SECRET_MANAGER";

    public static final String ERROR_CODE_UNAUTHORIZED = "PN_NATIONAL_REGISTRIES_UNAUTHORIZED";
    public static final String ERROR_CODE_INVALID_RECIPIENTTYPE = "PN_NATIONAL_REGISTRIES_INVALID_RECIPIENTTYPE";
    public static final String ERROR_CODE_INVALID_DOMICILETYPE = "PN_NATIONAL_REGISTRIES_INVALID_DOMICILETYPE";
    public static final String ERROR_CODE_INFOCAMERE_TOKEN_DURATION = "PN_NATIONAL_REGISTRIES_INFOCAMERE_TOKEN_DURATION";

    public static final String ERROR_CODE_ADE_LEGAL_OPENSAML_INIT = "PN_NATIONAL_REGISTRIES_ADE_LEGAL_OPENSAML_INIT";
    public static final String ERROR_CODE_ADE_LEGAL_LOAD_CERT = "PN_NATIONAL_REGISTRIES_ADE_LEGAL_LOAD_CERT";
    public static final String ERROR_CODE_ADE_LEGAL_LOAD_KEY = "PN_NATIONAL_REGISTRIES_ADE_LEGAL_LOAD_KEY";
    public static final String ERROR_CODE_ADE_LEGAL_CREATE_SOAP = "PN_NATIONAL_REGISTRIES_ADE_LEGAL_CREATE_SOAP";

    public static final String ERROR_MESSAGE_CLIENTASSERTION = "Errore di generazione client_assertion";
    public static final String ERROR_MESSAGE_ANPR = "Errore durante la chiamata al servizio E002 dell'E-Service C001 di ANPR";
    public static final String ERROR_MESSAGE_CHECK_CF = "Errore durante la chiamata al servizio VerificaCodiceFiscale";
    public static final String ERROR_MESSAGE_INFOCAMERE = "Errore durante la chiamata al servizio di InfoCamere";
    public static final String ERROR_MESSAGE_INIPEC = "Errore durante la chiamata al servizio iniPEC di InfoCamere";
    public static final String ERROR_MESSAGE_INIPEC_RETRY_EXHAUSTED_TO_SQS = "Errore durante il recupero della PEC richiesta - numero massimo di tentativi esaurito!";


    public static final String ERROR_MESSAGE_SECRET_MANAGER = "Secret not found";
    public static final String ERROR_MESSAGE_SECRET_MANAGER_CONVERTER = "Errore durante la conversione del Secret";

    public static final String ERROR_MESSSAGE_PDND_UNAUTHORIZED = "Errore di autorizzazione su PDND";
    public static final String ERROR_MESSAGE_ANPR_UNAUTHORIZED = "Errore di autorizzazione su ANPR";
    public static final String ERROR_MESSAGE_INAD_UNAUTHORIZED = "Errore di autorizzazione su INAD";
    public static final String ERROR_MESSAGE_INFOCAMERE_UNAUTHORIZED = "Errore di autorizzazione su InfoCamere";
    public static final String ERROR_MESSAGE_ADE_UNAUTHORIZED = "Errore di autorizzazione su AdE";
    public static final String ERROR_MESSAGE_INFOCAMERE_TOKEN_DURATION = "Errore, il token è scaduto";
    public static final String ERROR_MESSAGE_ADE_LEGAL_OPENSAML_INIT = "Errore durante l'inizializzazione di OpenSAML";
    public static final String ERROR_MESSAGE_ADE_LEGAL_LOAD_CERT = "Errore durante il caricamento del certificato";
    public static final String ERROR_MESSAGE_ADE_LEGAL_LOAD_KEY = "Errore durante il caricamento della private key";
    public static final String ERROR_MESSAGE_ADE_LEGAL_CREATE_SOAP = "Errore durante la creazione dell'envelope SOAP";

    public static final String ERROR_CODE_NATIONAL_REGISTRIES_HANDLEEVENTFAILED = "PN_NATIONAL_REGISTRIES_HANDLEEVENTFAILED";
    public static final String ERROR_CODE_NATIONAL_REGISTRIES_REQUIRED_BATCHID = "PN_NATIONAL_REGISTRIES_REQUIRED_BATCHID";
    public static final String ERROR_CODE_NATIONAL_REGISTRIES_CONDITIONALCHECKFAILED = "PN_NATIONAL_REGISTRIES_CONDITIONALCHECKFAILED";
    public static final String ERROR_CODE_NATIONAL_REGISTRIES_INVALIDREGISTRYFORPOLLING = "PN_NATIONAL_REGISTRIES_INVALIDREGISTRYFORPOLLING";
    public static final String ERROR_CODE_NATIONAL_REGISTRIES_INAD_RESPONSE_EMPTY = "PN_NATIONAL_REGISTRIES_INAD_RESPONSE_EMPTY";
    public static final String ERROR_CODE_NATIONAL_REGISTRIES_MISSINGPOLLINGID = "PN_NATIONAL_REGISTRIES_MISSINGPOLLINGID";

    public static final String ERROR_CODE_INVALID_REGISTRY = "PN_NATIONAL_REGISTRIES_INVALID_REGISTRY";

}
