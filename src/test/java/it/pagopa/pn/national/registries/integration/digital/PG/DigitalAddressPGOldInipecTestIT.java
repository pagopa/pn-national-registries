package it.pagopa.pn.national.registries.integration.digital.PG;

import it.pagopa.pn.national.registries.integration.PnNationalRegistriesTestApplication;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Scenari PG DIGITAL con old IniPEC attivo.
 *
 * <p>La suite IPA e' coperta da DigitalAddressPGTestIT: qui non si replicano
 * i successi IPA (WS23/WS05). I test IPA NotFound/InvalidPec proseguono
 * nello stesso scenario fino all'esito old IniPEC, evitando duplicati.
 */
@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
@TestPropertySource(properties = {
        "pn.national-registries.enable-inad-massive-api=false",
        "pn.national-registries.enable-old-inipec-flow=true",
        "pn.national-registries.dao.batch-request-table-name=" + DigitalAddressPGOldInipecTestIT.BATCH_REQUESTS_TABLE,
        "pn.national-registries.dao.batch-polling-table-name=" + DigitalAddressPGOldInipecTestIT.BATCH_POLLING_TABLE,
        "pn.national-registries.enable-pf-pec-fallback-flow=true",
        "pn.national-registries.inipec.polling-first-attempt-delay-seconds-per-cf=0",
        "pn.national-registries.inipec.polling-first-attempt-fixed-delay-seconds=0",
        "spring.task.scheduling.enabled=false"
})
public class DigitalAddressPGOldInipecTestIT extends AbstractDigitalPgLegacyIT {

    /**
     * IPA NotFound -> old IniPEC trovato.
     */
    @Test
    @Disabled()
    void Ipa_NotFound_ContinuesToOldInipecAndReturnsBusinessPec() {
    }

    /**
     * IPA NotFound -> old IniPEC con PEC impresa e professionali valide.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecBusinessAndAllProfessionalPecsAreReturned() {
    }

    /**
     * IPA NotFound -> old IniPEC con più PEC professionali valide.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipec_AllProfessionalPecsArePreserved() {
    }

    /**
     * IPA NotFound -> old IniPEC con PEC impresa invalida e professionale valida.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipec_InvalidBusinessPecKeepsValidProfessionalPec() {
    }


    /** old IniPEC submit 400: errore definitivo, nessun retry. */
    @Test
    @Disabled()
    void InipecBatch_SubmitHttp400_MarksRequestErrorWithoutRetry() {

    }

    /** old IniPEC submit 500: retry fino al limite, poi ERROR. */
    @Test
    @Disabled()
    void InipecBatch_SubmitHttp500_RetriesUntilMaxAndStops() {

    }

    /** old IniPEC ER: retry fino a ERROR. */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecErRetriesThenEndsInErrorAtConfiguredLimit() {

    }

    /** old IniPEC polling in progress: schedula retry. */
    @Test
    @Disabled
    void PG_Digital_FullFlow_OldInipecPollingInProgressSchedulesRetry() {
    }

    /** old IniPEC risposta con metadata errore: schedula retry. */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecErrorMetadataSchedulesRetry() {

    }

    /**
     * IPA NotFound -> old IniPEC con PEC invalida -> INAD.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecInvalidPecFallsBackToInadSync() {

    }

    /**
     * IPA NotFound -> old IniPEC ND -> INAD.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecNdFallsBackToInadSync() {

    }

    /**
     * IPA NotFound -> old IniPEC NF -> INAD.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecNfFallsBackToInadSync() {

    }

    /**
     * IPA NotFound -> old IniPEC senza CF richiesto -> INAD.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecMissingTaxIdFallsBackToInadSync() {

    }

}
