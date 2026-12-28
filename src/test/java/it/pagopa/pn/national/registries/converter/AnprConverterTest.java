package it.pagopa.pn.national.registries.converter;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.pagopa.pn.national.registries.config.AddressModeEnum;
import it.pagopa.pn.national.registries.config.NationalRegistriesConfig;
import it.pagopa.pn.national.registries.generated.openapi.msclient.anpr.v1.dto.*;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.GetAddressANPROKDto;
import it.pagopa.pn.national.registries.generated.openapi.server.v1.dto.ResidentialAddressDto;
import it.pagopa.pn.national.registries.service.*;
import it.pagopa.pn.national.registries.utils.GatewayUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnprConverterTest {

    private AnprConverter anprConverter;

    private NationalRegistriesConfig configs;

    @BeforeEach
    void setUp() {
        List<AnprAddressStrategy> strategyList = List.of(
                new AnprAddressOldStrategy(),
                new AnprAddressFullStrategy(),
                new AnprAddressOldMinimalStrategy(),
                new AnprAddressMinimalStrategy()
        );

        configs = new NationalRegistriesConfig();
        var anpr = new NationalRegistriesConfig.Anpr();
        anpr.setAddressCompositionMode(AddressModeEnum.FULL.name());
        anpr.setAddressMaxLength(44);
        configs.setAnpr(anpr);

        strategyList.forEach(strategy -> {
            if (strategy instanceof UtilsAnprAddressStrategy addressStrategy) {
                addressStrategy.setMaxLength(configs);
            }
        });

        anprConverter = new AnprConverter(strategyList, configs, new GatewayUtils(new ObjectMapper()));
    }

    /**
     * Method under test: {@link AnprConverter#convertToGetAddressANPROK(RispostaE002OK, String, it.pagopa.pn.national.registries.entity.NationalRegistriesRequest)}
     */
    @Test
    void testconvertToGetAddressANPROK() {
        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(new ArrayList<>());

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaAnomalie(new ArrayList<>());
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);
        assertNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    @Test
    void testconvertToGetAddressANPROK5() {
        RispostaE002OK responseE002OK = new RispostaE002OK();
        assertTrue(anprConverter.convertToGetAddressANPROK(responseE002OK, "Cf", null).getResidentialAddresses().isEmpty());
    }

    /**
     * Method under test: {@link AnprConverter#convertToGetAddressANPROK(RispostaE002OK, String, it.pagopa.pn.national.registries.entity.NationalRegistriesRequest)}
     */
    @Test
    void testconvertToGetAddressANPROK11() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getTipoDatiSoggettiEnte();

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaAnomalie(new ArrayList<>());
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);
        assertNotNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    private static TipoDatiSoggettiEnte getTipoDatiSoggettiEnte() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        List<TipoResidenza> tipoResidenzaList = new ArrayList<>();
        TipoResidenza tipoResidenza = new TipoResidenza();

        tipoResidenza.setPresso("presso");
        tipoResidenza.setTipoIndirizzo("4");

        tipoResidenzaList.add(tipoResidenza);
        tipoDatiSoggettiEnte.setResidenza(tipoResidenzaList);
        return tipoDatiSoggettiEnte;
    }


    /**
     * Method under test: {@link AnprConverter#convertToGetAddressANPROK(RispostaE002OK, String, it.pagopa.pn.national.registries.entity.NationalRegistriesRequest)}
     */
    @Test
    void testconvertToGetAddressANPROK2() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        List<TipoResidenza> tipoResidenzaList = createTipoResidenzaList();
        tipoDatiSoggettiEnte.setResidenza(tipoResidenzaList);

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaAnomalie(new ArrayList<>());
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);
        assertNotNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    private static List<TipoResidenza> createTipoResidenzaList() {
        List<TipoResidenza> tipoResidenzaList = new ArrayList<>();
        TipoResidenza tipoResidenza = new TipoResidenza();

        TipoIndirizzo tipoIndirizzo = createTipoIndirizzo();

        TipoLocalitaEstera1 tipoLocalitaEstera1 = new TipoLocalitaEstera1();
        TipoIndirizzoEstero tipoIndirizzoEstero = new TipoIndirizzoEstero();
        TipoDatoLocalitaEstera tipoDatoLocalitaEstera = new TipoDatoLocalitaEstera();
        tipoDatoLocalitaEstera.setDescrizioneLocalita("descrizione");
        tipoIndirizzoEstero.setLocalita(tipoDatoLocalitaEstera);

        tipoLocalitaEstera1.setIndirizzoEstero(tipoIndirizzoEstero);
        tipoResidenza.setLocalitaEstera(tipoLocalitaEstera1);

        tipoResidenza.setIndirizzo(tipoIndirizzo);
        tipoResidenza.setPresso("presso");
        tipoResidenza.setTipoIndirizzo("4");

        tipoResidenzaList.add(tipoResidenza);
        return tipoResidenzaList;
    }

    private static TipoIndirizzo createTipoIndirizzo() {
        TipoIndirizzo tipoIndirizzo = new TipoIndirizzo();
        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("70");
        tipoNumeroCivico.setLettera("A");
        TipoCivicoInterno tipoCivicoInterno = new TipoCivicoInterno();
        tipoCivicoInterno.setScala("42");
        tipoNumeroCivico.setCivicoInterno(tipoCivicoInterno);
        tipoIndirizzo.setNumeroCivico(tipoNumeroCivico);

        TipoToponimo tipoToponimo = new TipoToponimo();
        tipoToponimo.setSpecie("specie");
        tipoToponimo.setDenominazioneToponimo("denominazione Toponimo");
        tipoIndirizzo.setToponimo(tipoToponimo);
        tipoIndirizzo.setCap("00178");
        tipoIndirizzo.setFrazione("frazione");

        TipoComune tipoComune = new TipoComune();
        tipoComune.setNomeComune("nomeComune");
        tipoComune.setSiglaProvinciaIstat("RM");
        tipoIndirizzo.setComune(tipoComune);
        return tipoIndirizzo;
    }

    @Test
    void testconvertToGetAddressANPROK6() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);
        assertNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    private static TipoDatiSoggettiEnte getEnte() {
        TipoCodiceFiscale tipoCodiceFiscale = new TipoCodiceFiscale();
        tipoCodiceFiscale.setCodFiscale("Cf");
        tipoCodiceFiscale.setDataAttribuzioneValidita("Data Attribuzione Validita");
        tipoCodiceFiscale.setValiditaCF("Validita CF");

        TipoGeneralita tipoGeneralita = new TipoGeneralita();
        tipoGeneralita.setCodiceFiscale(tipoCodiceFiscale);

        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = new TipoDatiSoggettiEnte();
        tipoDatiSoggettiEnte.setGeneralita(tipoGeneralita);
        return tipoDatiSoggettiEnte;
    }

    @Test
    void testconvertToGetAddressANPROK7() {
        TipoGeneralita tipoGeneralita = new TipoGeneralita();

        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = new TipoDatiSoggettiEnte();
        tipoDatiSoggettiEnte.setGeneralita(tipoGeneralita);

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);
        assertNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    @Test
    void testconvertToGetAddressANPROK8() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);
        assertNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "cf2", null).getResidentialAddresses());
    }

    /**
     * Method under test: {@link AnprConverter#convertToGetAddressANPROK(RispostaE002OK, String, it.pagopa.pn.national.registries.entity.NationalRegistriesRequest)}
     */
    @Test
    void testconvertToGetAddressANPROK3() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        List<TipoResidenza> tipoResidenzaList = new ArrayList<>();
        TipoResidenza tipoResidenza = createTipoResidenza();

        tipoResidenzaList.add(tipoResidenza);
        tipoDatiSoggettiEnte.setResidenza(tipoResidenzaList);

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaAnomalie(new ArrayList<>());
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);
        assertNotNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    private static TipoResidenza createTipoResidenza() {
        TipoResidenza tipoResidenza = new TipoResidenza();

        TipoIndirizzo tipoIndirizzo = new TipoIndirizzo();
        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("70");
        tipoNumeroCivico.setLettera("A");
        tipoIndirizzo.setNumeroCivico(tipoNumeroCivico);

        TipoComune tipoComune = new TipoComune();
        tipoComune.setNomeComune("nomeComune");
        tipoComune.setSiglaProvinciaIstat("RM");
        tipoIndirizzo.setComune(tipoComune);

        TipoLocalitaEstera1 tipoLocalitaEstera1 = new TipoLocalitaEstera1();
        TipoIndirizzoEstero tipoIndirizzoEstero = new TipoIndirizzoEstero();
        TipoDatoLocalitaEstera tipoDatoLocalitaEstera = new TipoDatoLocalitaEstera();
        tipoDatoLocalitaEstera.setDescrizioneLocalita("descrizione");
        tipoIndirizzoEstero.setLocalita(tipoDatoLocalitaEstera);

        tipoLocalitaEstera1.setIndirizzoEstero(tipoIndirizzoEstero);
        tipoResidenza.setLocalitaEstera(tipoLocalitaEstera1);

        tipoResidenza.setIndirizzo(tipoIndirizzo);
        tipoResidenza.setPresso("presso");
        tipoResidenza.setTipoIndirizzo("4");
        return tipoResidenza;
    }

    @Test
    void testconvertToGetAddressANPROK4() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        List<TipoResidenza> tipoResidenzaList = new ArrayList<>();
        TipoResidenza tipoResidenza = createResidenza("1");

        tipoResidenzaList.add(tipoResidenza);
        tipoDatiSoggettiEnte.setResidenza(tipoResidenzaList);

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaAnomalie(new ArrayList<>());
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);

        List<ResidentialAddressDto> residentialAddresses = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses();
        assertEquals(1, residentialAddresses.size());
        assertNotNull(residentialAddresses.getFirst().getAddress());
        assertTrue(residentialAddresses.getFirst().getAddress().contains("70/1"));
    }

    private static TipoResidenza createResidenza(String number) {
        TipoResidenza tipoResidenza = new TipoResidenza();

        TipoIndirizzo tipoIndirizzo = getTipoIndirizzo(number);

        TipoLocalitaEstera1 tipoLocalitaEstera1 = new TipoLocalitaEstera1();
        TipoIndirizzoEstero tipoIndirizzoEstero = new TipoIndirizzoEstero();
        TipoDatoLocalitaEstera tipoDatoLocalitaEstera = new TipoDatoLocalitaEstera();
        tipoDatoLocalitaEstera.setDescrizioneLocalita("descrizione");
        tipoIndirizzoEstero.setLocalita(tipoDatoLocalitaEstera);

        tipoLocalitaEstera1.setIndirizzoEstero(tipoIndirizzoEstero);
        tipoResidenza.setLocalitaEstera(tipoLocalitaEstera1);

        tipoResidenza.setIndirizzo(tipoIndirizzo);
        tipoResidenza.setPresso("presso");
        tipoResidenza.setTipoIndirizzo("4");
        return tipoResidenza;
    }

    private static TipoIndirizzo getTipoIndirizzo(String number) {
        TipoToponimo tipoToponimo = new TipoToponimo();
        tipoToponimo.setDenominazioneToponimo("denToponimo");
        tipoToponimo.setSpecie("specie");
        tipoToponimo.setCodToponimo("codToponimo");
        tipoToponimo.setSpecieFonte("specieFonte");
        tipoToponimo.setToponimoFonte("toponimoFonte");

        return createTipoIndirizzo(number, tipoToponimo);
    }

    private static TipoIndirizzo createTipoIndirizzo(String number, TipoToponimo tipoToponimo) {
        TipoIndirizzo tipoIndirizzo = new TipoIndirizzo();
        tipoIndirizzo.setToponimo(tipoToponimo);
        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("70");
        tipoNumeroCivico.setLettera(number);
        tipoIndirizzo.setNumeroCivico(tipoNumeroCivico);

        TipoComune tipoComune = new TipoComune();
        tipoComune.setNomeComune("nomeComune");
        tipoComune.setSiglaProvinciaIstat("RM");
        tipoIndirizzo.setComune(tipoComune);
        return tipoIndirizzo;
    }

    @Test
    void testconvertToGetAddressANPROK12() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        List<TipoResidenza> tipoResidenzaList = new ArrayList<>();
        TipoResidenza tipoResidenza = createResidenza("1L");

        tipoResidenzaList.add(tipoResidenza);
        tipoDatiSoggettiEnte.setResidenza(tipoResidenzaList);

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaAnomalie(new ArrayList<>());
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);

        List<ResidentialAddressDto> residentialAddresses = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses();
        assertEquals(1, residentialAddresses.size());
        assertNotNull(residentialAddresses.getFirst().getAddress());
        assertTrue(residentialAddresses.getFirst().getAddress().contains("70/1L"));
    }

    @Test
    void testconvertToGetAddressANPROK16() {
        TipoResidenza tipoResidenza = createResidenza("A");
        assertNotNull(tipoResidenza.getIndirizzo());
        assertNotNull(tipoResidenza.getIndirizzo().getNumeroCivico());
        tipoResidenza.getIndirizzo().getNumeroCivico().setNumero(null);
        RispostaE002OK rispostaE002OK = responseWithSubject(getEnte(), tipoResidenza);

        List<ResidentialAddressDto> residentialAddresses = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses();
        assertEquals(1, residentialAddresses.size());
        assertNotNull(residentialAddresses.getFirst().getAddress());
        assertTrue(residentialAddresses.getFirst().getAddress().contains("A"));
    }

    @Test
    void testconvertToGetAddressANPROK15() {
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte = getEnte();

        List<TipoResidenza> tipoResidenzaList = new ArrayList<>();
        TipoResidenza tipoResidenza = createResidenza("A");

        tipoResidenzaList.add(tipoResidenza);
        tipoDatiSoggettiEnte.setResidenza(tipoResidenzaList);

        ArrayList<TipoDatiSoggettiEnte> tipoDatiSoggettiEnteList = new ArrayList<>();
        tipoDatiSoggettiEnteList.add(tipoDatiSoggettiEnte);

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(tipoDatiSoggettiEnteList);

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaAnomalie(new ArrayList<>());
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);

        List<ResidentialAddressDto> residentialAddresses = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses();
        assertEquals(1, residentialAddresses.size());
        assertNotNull(residentialAddresses.getFirst().getAddress());
        assertTrue(residentialAddresses.getFirst().getAddress().contains("70/A"));
    }

    @Test
    void testconvertToGetAddressANPROK9() {
        TipoResidenza tipoResidenza = createForeignResidence(false);
        RispostaE002OK rispostaE002OK = responseWithSubject(getEnte(), tipoResidenza);
        assertNotNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    @Test
    void testconvertToGetAddressANPROK10() {
        TipoResidenza tipoResidenza = createForeignResidence(true);
        RispostaE002OK rispostaE002OK = responseWithSubject(getEnte(), tipoResidenza);
        assertNotNull(anprConverter.convertToGetAddressANPROK(rispostaE002OK, "Cf", null).getResidentialAddresses());
    }

    @Test
    void testConvertConFiltroPerDataDecorrenza() {
        TipoResidenza tipoResidenza1 = new TipoResidenza();
        tipoResidenza1.setTipoIndirizzo("t1");
        tipoResidenza1.setDataDecorrenzaResidenza("2022-11-01");
        TipoResidenza tipoResidenza2 = new TipoResidenza();
        tipoResidenza2.setTipoIndirizzo("t2");
        tipoResidenza2.setDataDecorrenzaResidenza("2022-12-01");
        TipoResidenza tipoResidenza3 = new TipoResidenza();
        tipoResidenza3.setDataDecorrenzaResidenza("");
        tipoResidenza3.setTipoIndirizzo("t3");
        TipoResidenza tipoResidenza4 = new TipoResidenza();
        tipoResidenza4.setTipoIndirizzo("t4");

        TipoDatiSoggettiEnte tipoDatiSoggettiEnte1 = createSubject("COD_FISCALE_1", tipoResidenza1, tipoResidenza2, tipoResidenza3, tipoResidenza4);
        TipoDatiSoggettiEnte tipoDatiSoggettiEnte2 = createSubject("COD_FISCALE_2");
        // mi aspetto che questo subject venga scartato perché il CF non combacia

        TipoListaSoggetti tipoListaSoggetti = new TipoListaSoggetti();
        tipoListaSoggetti.setDatiSoggetto(List.of(tipoDatiSoggettiEnte1, tipoDatiSoggettiEnte2));

        RispostaE002OK rispostaE002OK = new RispostaE002OK();
        rispostaE002OK.setListaSoggetti(tipoListaSoggetti);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses());
        assertEquals(1, response.getResidentialAddresses().size());
        assertEquals("t2", response.getResidentialAddresses().getFirst().getDescription());
    }

    @Test
    void testConvertConDatiAddressDetail() {
        TipoCivicoInterno tipoCivicoInterno = new TipoCivicoInterno();
        tipoCivicoInterno.setCorte("2");
        tipoCivicoInterno.setIsolato("8");
        tipoCivicoInterno.setScala("9");
        tipoCivicoInterno.setScalaEsterna("PAL 8C");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setColore("1");
        tipoNumeroCivico.setCivicoInterno(tipoCivicoInterno);

        TipoResidenza tipoResidenza1 = createResidenceWithoutToponym(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses());
        assertNotNull(response.getResidentialAddresses().getFirst().getAddressDetail());
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("R"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("2"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("9"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("PAL 8C"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("8"));
    }

    @Test
    void testConvertConDatiAddressDetailInterni() {
        TipoCivicoInterno tipoCivicoInterno = new TipoCivicoInterno();
        tipoCivicoInterno.setInterno1("1");
        tipoCivicoInterno.setEspInterno1("A");
        tipoCivicoInterno.setInterno2("5");
        tipoCivicoInterno.setEspInterno2("B");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setColore("1");
        tipoNumeroCivico.setCivicoInterno(tipoCivicoInterno);

        TipoResidenza tipoResidenza1 = createResidenceWithoutToponym(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses());
        assertNotNull(response.getResidentialAddresses().getFirst().getAddressDetail());
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("1 A"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("5 B"));
    }

    @Test
    void testCreateAddressDetailDoesNotExceed44Chars() {
        TipoCivicoInterno civicoInterno = new TipoCivicoInterno();
        civicoInterno.setScala("  SCALA-1234567890   ");
        civicoInterno.setCorte("CORTE-ABCDEFGHIJ");
        civicoInterno.setInterno1("INTERNO1-XYZ");
        civicoInterno.setEspInterno1("ESP1");
        civicoInterno.setInterno2("INTERNO2");
        civicoInterno.setEspInterno2("ESP2");
        civicoInterno.setScalaEsterna("SCALAESTERNA");
        civicoInterno.setSecondario("SECONDARIO");
        civicoInterno.setPiano("PIANO");
        civicoInterno.setNui("NUI");
        civicoInterno.setIsolato("ISOLATO");

        TipoNumeroCivico numeroCivico = new TipoNumeroCivico();
        numeroCivico.setColore("1");
        numeroCivico.setCivicoInterno(civicoInterno);

        TipoResidenza residenza = createResidenceWithoutToponym(numeroCivico, "t1");
        RispostaE002OK risposta = responseWithResidence(residenza);

        // Act
        GetAddressANPROKDto out = anprConverter.convertToGetAddressANPROK(risposta, "COD_FISCALE_1", null);
        String detail = out.getResidentialAddresses().getFirst().getAddressDetail();

        // Assert
        assertNotNull(detail);
        assertTrue(detail.length() <= 44);
    }

    @Test
    void testConvertConDatiAddressDetailModeNotRecognised() {
        configs.getAnpr().setAddressCompositionMode("TEST");
        TipoCivicoInterno tipoCivicoInterno = new TipoCivicoInterno();
        tipoCivicoInterno.setCorte("2");
        tipoCivicoInterno.setIsolato("8");
        tipoCivicoInterno.setScala("9");
        tipoCivicoInterno.setScalaEsterna("PAL 8C");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setColore("1");
        tipoNumeroCivico.setCivicoInterno(tipoCivicoInterno);

        TipoResidenza tipoResidenza1 = createResidenceWithoutToponym(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses());
        assertNotNull(response.getResidentialAddresses().getFirst().getAddressDetail());
        assertFalse(response.getResidentialAddresses().getFirst().getAddressDetail().contains("R"));
        assertFalse(response.getResidentialAddresses().getFirst().getAddressDetail().contains("2"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddressDetail().contains("9"));
        assertFalse(response.getResidentialAddresses().getFirst().getAddressDetail().contains("PAL 8C"));
        assertFalse(response.getResidentialAddresses().getFirst().getAddressDetail().contains("8"));
    }

    @Test
    void testConvertConCampiAggiuntivi() {
        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setEsponente1("600");
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");

        TipoResidenza tipoResidenza1 = createResidence(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses().getFirst().getAddress());
        assertTrue(response.getResidentialAddresses().getFirst().getAddress().contains("600"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddress().contains("22/B"));
    }

    @Test
    void testConvertConCampiAggiuntiviMetrico() {
        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setMetrico("100");
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");

        TipoResidenza tipoResidenza1 = createResidence(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses().getFirst().getAddress());
        assertTrue(response.getResidentialAddresses().getFirst().getAddress().contains("KM 100"));
        assertFalse(response.getResidentialAddresses().getFirst().getAddress().contains("22/B"));
    }

    @Test
    void testConvertConCampiAggiuntiviSNC() {
        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setProgSNC("1");
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");

        TipoResidenza tipoResidenza1 = createResidence(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses().getFirst().getAddress());
        assertTrue(response.getResidentialAddresses().getFirst().getAddress().contains("SNC"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddress().contains("22/B"));
    }

    @Test
    void testConvertConColoreNonValido() {
        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setProgSNC("1");
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");
        tipoNumeroCivico.setColore("23441");

        TipoResidenza tipoResidenza1 = createResidence(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertNotNull(response.getResidentialAddresses().getFirst().getAddress());
        assertTrue(response.getResidentialAddresses().getFirst().getAddress().contains("SNC"));
        assertTrue(response.getResidentialAddresses().getFirst().getAddress().contains("22/B"));
        assertFalse(response.getResidentialAddresses().getFirst().getAddress().contains("23441"));
    }

    @Test
    void testConvertMinimalConMetricoECivico() {
        configs.getAnpr().setAddressCompositionMode("OLD_MINIMAL");
        TipoCivicoInterno tipoCivicoInterno = new TipoCivicoInterno();
        tipoCivicoInterno.setIsolato("8");
        tipoCivicoInterno.setScala("9");
        tipoCivicoInterno.setScalaEsterna("S5");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");
        tipoNumeroCivico.setMetrico("100");
        tipoNumeroCivico.setEsponente1("600");
        tipoNumeroCivico.setCivicoInterno(tipoCivicoInterno);

        TipoResidenza tipoResidenza1 = createResidence(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertEquals("specie denominazione Toponimo 22/B KM 100",
                response.getResidentialAddresses().getFirst().getAddress());
        assertEquals("Scala 9 Scala est. S5",
                response.getResidentialAddresses().getFirst().getAddressDetail());
    }

    @Test
    void testConvertNewMinimal() {
        configs.getAnpr().setAddressCompositionMode("MINIMAL");
        TipoCivicoInterno tipoCivicoInterno = new TipoCivicoInterno();
        tipoCivicoInterno.setIsolato("8");
        tipoCivicoInterno.setScala("9");
        tipoCivicoInterno.setScalaEsterna("S5");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");
        tipoNumeroCivico.setEsponente1("600");
        tipoNumeroCivico.setCivicoInterno(tipoCivicoInterno);

        TipoResidenza tipoResidenza1 = createResidence(tipoNumeroCivico, "t1");

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza1);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertNotNull(response);
        assertEquals("specie denominazione Toponimo 22/B 600",
                response.getResidentialAddresses().getFirst().getAddress());
        assertEquals("Scala 9 Scala est. S5",
                response.getResidentialAddresses().getFirst().getAddressDetail());

        tipoNumeroCivico.setEsponente1(" 600 ");
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B 600",
                response.getResidentialAddresses().getFirst().getAddress());

        tipoNumeroCivico.setEsponente1(null);
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B",
                response.getResidentialAddresses().getFirst().getAddress());

        tipoNumeroCivico.setEsponente1("");
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B",
                response.getResidentialAddresses().getFirst().getAddress());

        tipoNumeroCivico.setEsponente1("   ");
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B",
                response.getResidentialAddresses().getFirst().getAddress());

        tipoNumeroCivico.setEsponente1("600");
        tipoNumeroCivico.setMetrico("0");
        tipoNumeroCivico.setProgSNC("0");
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B 600",
                response.getResidentialAddresses().getFirst().getAddress());
    }

    @Test
    void testConvertNewMinimalConEsponenteAlLimiteDi44Caratteri() {
        configs.getAnpr().setAddressCompositionMode("MINIMAL");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");
        tipoNumeroCivico.setEsponente1("123456789");

        TipoResidenza tipoResidenza = createResidence(tipoNumeroCivico, null);

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B 123456789",
                response.getResidentialAddresses().getFirst().getAddress());

        tipoNumeroCivico.setEsponente1("1234567890");
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B",
                response.getResidentialAddresses().getFirst().getAddress());
    }

    @Test
    void testConvertNewMinimalConMetricoESncIgnoraEsponente() {
        configs.getAnpr().setAddressCompositionMode("MINIMAL");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");
        tipoNumeroCivico.setEsponente1("600");
        tipoNumeroCivico.setMetrico("100");

        TipoResidenza tipoResidenza = createResidence(tipoNumeroCivico, null);

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B KM 100",
                response.getResidentialAddresses().getFirst().getAddress());

        tipoNumeroCivico.setMetrico(null);
        tipoNumeroCivico.setProgSNC("1");
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B SNC",
                response.getResidentialAddresses().getFirst().getAddress());
    }

    @Test
    void testConvertOldMinimalIgnoraEsponente() {
        configs.getAnpr().setAddressCompositionMode("OLD_MINIMAL");

        TipoNumeroCivico tipoNumeroCivico = new TipoNumeroCivico();
        tipoNumeroCivico.setNumero("22");
        tipoNumeroCivico.setLettera("B");
        tipoNumeroCivico.setEsponente1("600");

        TipoCivicoInterno tipoCivicoInterno = new TipoCivicoInterno();
        tipoCivicoInterno.setScala("9");
        tipoCivicoInterno.setScalaEsterna("S5");
        tipoNumeroCivico.setCivicoInterno(tipoCivicoInterno);

        TipoResidenza tipoResidenza = createResidence(tipoNumeroCivico, null);

        RispostaE002OK rispostaE002OK = responseWithResidence(tipoResidenza);

        GetAddressANPROKDto response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B",
                response.getResidentialAddresses().getFirst().getAddress());
        assertEquals("Scala 9 Scala est. S5",
                response.getResidentialAddresses().getFirst().getAddressDetail());

        tipoNumeroCivico.setEsponente1(null);
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B",
                response.getResidentialAddresses().getFirst().getAddress());

        tipoNumeroCivico.setEsponente1("600");
        tipoNumeroCivico.setProgSNC("1");
        response = anprConverter.convertToGetAddressANPROK(rispostaE002OK, "COD_FISCALE_1", null);
        assertEquals("specie denominazione Toponimo 22/B SNC",
                response.getResidentialAddresses().getFirst().getAddress());
    }


    private static TipoResidenza createResidence(TipoNumeroCivico numeroCivico, String tipoIndirizzo) {
        TipoToponimo toponimo = new TipoToponimo();
        toponimo.setSpecie("specie");
        toponimo.setDenominazioneToponimo("denominazione Toponimo");
        TipoResidenza residenza = createResidenceWithoutToponym(numeroCivico, tipoIndirizzo);
        assertNotNull(residenza.getIndirizzo());
        residenza.getIndirizzo().setToponimo(toponimo);
        return residenza;
    }

    private static TipoResidenza createResidenceWithoutToponym(TipoNumeroCivico numeroCivico, String tipoIndirizzo) {
        TipoIndirizzo indirizzo = new TipoIndirizzo();
        indirizzo.setNumeroCivico(numeroCivico);
        TipoResidenza residenza = new TipoResidenza();
        if (tipoIndirizzo != null) residenza.setTipoIndirizzo(tipoIndirizzo);
        residenza.setDataDecorrenzaResidenza("2022-11-01");
        residenza.setIndirizzo(indirizzo);
        return residenza;
    }

    private static TipoDatiSoggettiEnte createSubject(String cf, TipoResidenza... residences) {
        TipoCodiceFiscale codiceFiscale = new TipoCodiceFiscale();
        codiceFiscale.setCodFiscale(cf);
        TipoGeneralita generalita = new TipoGeneralita();
        generalita.setCodiceFiscale(codiceFiscale);
        TipoDatiSoggettiEnte soggetto = new TipoDatiSoggettiEnte();
        soggetto.setGeneralita(generalita);
        if (residences.length > 0) soggetto.setResidenza(List.of(residences));
        return soggetto;
    }

    private static RispostaE002OK responseWithSubject(TipoDatiSoggettiEnte soggetto, TipoResidenza residence) {
        soggetto.setResidenza(List.of(residence));
        TipoListaSoggetti lista = new TipoListaSoggetti();
        lista.setDatiSoggetto(List.of(soggetto));
        RispostaE002OK risposta = new RispostaE002OK();
        risposta.setListaAnomalie(new ArrayList<>());
        risposta.setListaSoggetti(lista);
        return risposta;
    }

    private static TipoResidenza createForeignResidence(boolean withToponym) {
        TipoDatoLocalitaEstera localita = new TipoDatoLocalitaEstera();
        localita.setDescrizioneLocalita("descrizione");
        TipoIndirizzoEstero indirizzo = new TipoIndirizzoEstero();
        indirizzo.setLocalita(localita);
        if (withToponym) {
            TipoToponimoEstero toponimo = new TipoToponimoEstero();
            toponimo.setNumeroCivico("34");
            toponimo.setDenominazione("via");
            indirizzo.setToponimo(toponimo);
        }
        TipoLocalitaEstera1 localitaEstera = new TipoLocalitaEstera1();
        localitaEstera.setIndirizzoEstero(indirizzo);
        TipoResidenza residenza = new TipoResidenza();
        residenza.setLocalitaEstera(localitaEstera);
        residenza.setPresso("presso");
        residenza.setTipoIndirizzo("4");
        return residenza;
    }

    private static RispostaE002OK responseWithResidence(TipoResidenza... residences) {
        TipoDatiSoggettiEnte soggetto = createSubject("COD_FISCALE_1", residences);
        TipoListaSoggetti lista = new TipoListaSoggetti();
        lista.setDatiSoggetto(List.of(soggetto));
        RispostaE002OK risposta = new RispostaE002OK();
        risposta.setListaSoggetti(lista);
        return risposta;
    }
}
