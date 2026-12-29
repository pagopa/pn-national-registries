package it.pagopa.pn.national.registries.integration.digital.PG;

import it.pagopa.pn.national.registries.integration.PnNationalRegistriesTestApplication;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Scenari PG DIGITAL con old IniPEC e INAD massivo attivi.
 *
 * <p>La copertura dei casi che terminano in IPA o old IniPEC e' demandata
 * alle rispettive suite. Qui si testano soltanto i percorsi che raggiungono
 * INAD massivo e i comportamenti specifici del relativo batch/polling.</p>
 *
 * <p>I test sono temporaneamente disabilitati in attesa del refactoring.</p>
 */
@SpringBootTest(classes = PnNationalRegistriesTestApplication.class)
@TestPropertySource(properties = {
        "pn.national-registries.dao.batchesTableName=pn-NationalRegistriesBatches",
        "pn.national-registries.inipec.batch-request-pk-separator=~",
        "pn.national-registries.enable-old-inipec-flow=false",
        "pn.national-registries.dao.batch-request-table-name=" + DigitalAddressPGOldInipecMassiveTestIT.BATCH_REQUESTS_TABLE,
        "pn.national-registries.dao.batch-polling-table-name=" + DigitalAddressPGOldInipecMassiveTestIT.BATCH_POLLING_TABLE,
        "pn.national-registries.enable-inad-massive-api=true",
        "pn.national-registries.enable-pf-pec-fallback-flow=true",
        "pn.national-registries.inipec.max-batch-size=20",
        "pn.national-registries.inipec.polling-first-attempt-delay-seconds-per-cf=0",
        "pn.national-registries.inipec.polling-first-attempt-fixed-delay-seconds=0",
        "pn.national-registries.inad.max-batch-size=9",
        "pn.national-registries.query-limit=2",
        "pn.national-registries.inad.request-oldest-max-waiting-seconds=60",
        "pn.national-registries.inad.request-max-retry=2",
        "pn.national-registries.inad.request-retry-after=0",
        "pn.national-registries.inad.polling-first-attempt-delay-seconds-per-cf=0",
        "pn.national-registries.inad.polling-first-attempt-fixed-delay-seconds=0",
        "pn.national-registries.inad.polling-error-max-retry=5",
        "pn.national-registries.inad.polling-in-progress-max-retry=10",
        "pn.national-registries.inad.polling-error-retry-after=1",
        "pn.national-registries.inad.polling-in-progress-retry-after=1",
        "spring.task.scheduling.enabled=false"
})
public class DigitalAddressPGMassiveTestIT extends AbstractDigitalPgLegacyIT {


    /**
     * * IPA NotFound -> old IniPEC NotFound -> Errore HTTP 400 durante il submit del batch INAD: tutte le richieste diventano ERROR
     * senza creare un batch e senza essere reinviate.
     */
    @Test
    @Disabled()
    void InadBatch_SubmitHttp400_MarksAllRequestsErrorWithoutRetry() {
    }

    /**
     * * IPA NotFound -> old IniPEC NotFound -> Submit INAD HTTP 500: primo tentativo NOT_WORKED/retryCount=1,
     * secondo tentativo ERROR/retryCount=2; nessun terzo invio.
     */
    @Test
    @Disabled()
    void InadBatch_SubmitHttp500_RetriesUntilMaxAndStops() {
    }

    /**
     * IPA NotFound -> old IniPEC NotFound -> INAD massivo.
     */
    @Test
    @Disabled()
    void PG_Digital_FullFlow_OldInipecInvalidPec_ContinuesToInadMassive() {
    }

    /**
     * * IPA NotFound -> old IniPEC NotFound -> INAD massivo con PEC impresa valida.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_BusinessFound() {
    }

    /**
     * * IPA NotFound -> old IniPEC NotFound -> INAD massivo NotFound: la P.IVA richiesta non compare nel risultato.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_NotFound() {
    }

    /**
     * * IPA NotFound -> old IniPEC NotFound -> INAD massivo con lista PEC vuota.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_EmptyList() {
    }

    /**
     * * IPA NotFound -> old IniPEC NotFound -> INAD massivo con PEC impresa scaduta.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_BusinessExpired() {
    }


    /**
     * IPA NotFound -> old IniPEC NotFound -> INAD massivo con più PEC impresa - not found
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_MultipleBusiness_notfound() {
    }

    /**
     * INAD massivo con PEC impresa e professionale: per PG la presenza di più indirizzi
     * non produce un domicilio digitale selezionabile.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_BusinessAndProfessional_ReturnsEmpty() {
    }

    /**
     * INAD massivo con PEC impresa assente e professionale presente.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_BusinessMissing_ProfessionalPresent() {
    }

    /**
     * INAD massivo con PEC impresa invalida e professionale valida.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_BusinessInvalid_ProfessionalValid() {
    }

    /**
     * INAD massivo con PEC impresa assente e più PEC professionali.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_MultipleProfessionals() {
    }

    /**
     * Errore tecnico INAD massivo durante il recupero del risultato.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_Error() {
    }

    /**
     * Provider accetta il batch ma la persistenza locale fallisce: al retry viene creato un nuovo batch.
     */
    @Test
    @Disabled()
    void InadBatch_ProviderAcceptedThenPersistenceFails_RestartCreatesNewBatchForRequests() {
    }

    /**
     * Aggiornamento parziale delle request: il nuovo batch prende solo quella rimasta NOT_WORKED.
     */
    @Test
    @Disabled()
    void InadBatch_PartialRequestWorkingUpdate_RestartCreatesNewBatchOnlyForRemainingRequest() {
    }

    /**
     * Replay del polling dopo persistenza parziale: completa solo la request rimasta WORKING.
     */
    @Test
    @Disabled()
    void InadPolling_PartialRequestProcessing_ReplayCompletesOnlyRemainingRequest() {
    }

    /**
     * Esaurimento dei retry INAD attraverso cicli reali di polling.
     */
    @Test
    @Disabled()
    void InadPolling_ErrorRetryExhaustion_AcrossRealCycles() {
    }
}
