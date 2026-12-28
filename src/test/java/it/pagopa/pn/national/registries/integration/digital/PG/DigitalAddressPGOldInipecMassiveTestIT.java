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
        "pn.national-registries.enable-old-inipec-flow=true",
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
public class DigitalAddressPGOldInipecMassiveTestIT extends AbstractDigitalPgLegacyIT {

    /**
     * * IPA NotFound -> old IniPEC NotFound -> INAD massivo found.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_BusinessFound() {
    }


    /**
     * * IPA NotFound -> old IniPEC NotFound -> INAD massivo not found.
     */
    @Test
    @Disabled()
    void PG_Digital_INAD_Massive_EmptyList() {
    }

}
