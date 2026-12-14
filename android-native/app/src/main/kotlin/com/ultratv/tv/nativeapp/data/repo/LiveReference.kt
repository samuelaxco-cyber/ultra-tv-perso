package com.ultratv.tv.nativeapp.data.repo

/**
 * Référence des chaînes connues des catégories maison du Direct (1.5.50) : Québec, Sports FR, Sports EN, Films FR,
 * Films EN, Nouvelles, Jeunesse, Découverte, France, Canada anglais.
 *
 * Chaque chaîne de référence a ses noms possibles ([Ref.aliases], déjà pliés par [LiveUltra.fold] : majuscules, sans
 * accents ni ponctuation, « + » écrit PLUS, chiffres séparés des lettres) et les pays de préfixe admis (« CA: », « CA FR: »,
 * « FR| »…). Un nom sans préfixe de pays n'est retenu que si [Ref.bare] (nom sans ambiguïté). [Ref.fr] départage les
 * chaînes dont le même nom existe en français et en anglais au Canada (Télétoon, Disney) : vrai = préfixe « FR » exigé,
 * faux = refusé. [Ref.regional] : « TVA MONTREAL », « CTV TORONTO »… sont la même chaîne (Montréal préférée).
 *
 * L'ordre de cette liste est l'ordre d'affichage dans chaque catégorie. Rien n'est inventé à l'écran : une chaîne de
 * référence absente du fournisseur n'apparaît pas.
 */
object LiveReference {
    enum class Group(val id: String) {
        QC("qc"), SPORT_FR("sportfr"), SPORT_EN("sporten"), FILMS_FR("filmsfr"), FILMS_EN("filmsen"),
        NEWS("news"), KIDS("kids"), DOCS("docs"), FRANCE("france"), CANADA_EN("caen"),
    }

    data class Ref(
        val key: String,
        val groups: List<Group>,
        val aliases: List<String>,
        val countries: Set<String>,
        val bare: Boolean = true,
        val fr: Boolean? = null,
        val regional: Boolean = false,
    )

    private val CA = setOf("CA")
    private val FRA = setOf("FR", "BE", "CH")
    private val US = setOf("US")
    private val NA = setOf("US", "CA")
    private val UK = setOf("UK", "GB")

    private fun r(
        key: String, groups: List<Group>, countries: Set<String>, aliases: String,
        bare: Boolean = true, fr: Boolean? = null, regional: Boolean = false,
    ) = Ref(key, groups, aliases.split('|').map { LiveUltra.fold(it) }.filter { it.isNotEmpty() }.distinct(), countries, bare, fr, regional)

    private val qc = listOf(Group.QC)

    val all: List<Ref> = listOf(
        // ── Québec : généralistes et info ──
        r("tva", qc, CA, "TVA|TVA MONTREAL", regional = true),
        r("ici-tele", qc, CA, "ICI TELE|ICI RADIO CANADA TELE|ICI RADIO CANADA|RADIO CANADA|RADIO CANADA TELE|ICI TELE RADIO CANADA|SRC|CBFT", regional = true),
        r("noovo", qc, CA, "NOOVO|V TELE", regional = true),
        r("tele-quebec", qc, CA, "TELE QUEBEC|TELEQUEBEC"),
        r("lcn", listOf(Group.QC, Group.NEWS), CA, "LCN|TVA NOUVELLES|LCN TVA"),
        r("rdi", listOf(Group.QC, Group.NEWS), CA, "RDI|ICI RDI"),
        // ── Sports québécois ──
        r("rds", listOf(Group.QC, Group.SPORT_FR), CA, "RDS|RDS 1"),
        r("rds2", listOf(Group.QC, Group.SPORT_FR), CA, "RDS 2"),
        r("rds-info", listOf(Group.QC, Group.SPORT_FR), CA, "RDS INFO"),
        r("tva-sports", listOf(Group.QC, Group.SPORT_FR), CA, "TVA SPORTS|TVA SPORTS 1|TVA SPORT|TVA SPORT 1"),
        r("tva-sports2", listOf(Group.QC, Group.SPORT_FR), CA, "TVA SPORTS 2|TVA SPORT 2"),
        r("tva-sports3", listOf(Group.QC, Group.SPORT_FR), CA, "TVA SPORTS 3|TVA SPORT 3"),
        // ── Québec : spécialisées ──
        r("canal-d", listOf(Group.QC, Group.DOCS), CA, "CANAL D"),
        r("canal-vie", qc, CA, "CANAL VIE"),
        r("z", qc, CA, "Z|ZTELE|Z TELE", bare = false),
        r("series-plus", listOf(Group.QC, Group.FILMS_FR), CA, "SERIES PLUS", bare = false),
        r("historia", listOf(Group.QC, Group.DOCS), CA, "HISTORIA"),
        r("addik", listOf(Group.QC, Group.FILMS_FR), CA, "ADDIK|ADDIKTV|ADDIK TV"),
        r("max-qc", listOf(Group.QC, Group.FILMS_FR), CA, "MAX", bare = false),
        r("prise2", listOf(Group.QC, Group.FILMS_FR), CA, "PRISE 2"),
        r("elle-fictions", listOf(Group.QC, Group.FILMS_FR), CA, "ELLE FICTIONS"),
        r("casa", qc, CA, "CASA"),
        r("evasion", listOf(Group.QC, Group.DOCS), CA, "EVASION"),
        r("zeste", qc, CA, "ZESTE"),
        r("unis", qc, CA, "UNIS|UNIS TV|TV5 UNIS"),
        r("tv5-qc", qc, CA, "TV5|TV5 QUEBEC CANADA|TV5 QUEBEC", bare = false),
        r("savoir", listOf(Group.QC, Group.DOCS), CA, "SAVOIR MEDIA|SAVOIR"),
        r("artv", qc, CA, "ARTV|ICI ARTV"),
        r("explora", listOf(Group.QC, Group.DOCS), CA, "EXPLORA|ICI EXPLORA"),
        r("investigation", qc, CA, "INVESTIGATION|CANAL INVESTIGATION", bare = false),
        r("moi-cie", qc, CA, "MOI ET CIE|MOI CIE|MOIETCIE"),
        r("planete-plus", listOf(Group.QC, Group.DOCS), CA, "PLANETE PLUS", bare = false),
        r("meteomedia", qc, CA, "METEOMEDIA|METEO MEDIA"),
        r("ami-tele", qc, CA, "AMI TELE"),
        r("tfo", qc, CA, "TFO"),
        r("super-ecran1", listOf(Group.QC, Group.FILMS_FR), CA, "SUPER ECRAN|SUPER ECRAN 1"),
        r("super-ecran2", listOf(Group.QC, Group.FILMS_FR), CA, "SUPER ECRAN 2"),
        r("super-ecran3", listOf(Group.QC, Group.FILMS_FR), CA, "SUPER ECRAN 3"),
        r("super-ecran4", listOf(Group.QC, Group.FILMS_FR), CA, "SUPER ECRAN 4"),
        r("cinepop", listOf(Group.QC, Group.FILMS_FR), CA, "CINEPOP"),
        r("teletoon-fr", listOf(Group.QC, Group.KIDS), CA, "TELETOON", bare = false, fr = true),
        r("yoopa", listOf(Group.QC, Group.KIDS), CA, "YOOPA"),
        r("disney-fr", listOf(Group.QC, Group.KIDS), CA, "LA CHAINE DISNEY|DISNEY CHANNEL|DISNEY", bare = false, fr = true),
        // ── Sports en français (France) ──
        r("bein1-fr", listOf(Group.SPORT_FR), FRA, "BEIN SPORTS 1|BEIN SPORT 1|BEIN SPORTS", bare = false),
        r("bein2-fr", listOf(Group.SPORT_FR), FRA, "BEIN SPORTS 2|BEIN SPORT 2", bare = false),
        r("bein3-fr", listOf(Group.SPORT_FR), FRA, "BEIN SPORTS 3|BEIN SPORT 3", bare = false),
        r("canal-sport", listOf(Group.SPORT_FR), FRA, "CANAL PLUS SPORT|CANAL SPORT"),
        r("canal-sport360", listOf(Group.SPORT_FR), FRA, "CANAL PLUS SPORT 360|CANAL SPORT 360"),
        r("canal-foot", listOf(Group.SPORT_FR), FRA, "CANAL PLUS FOOT|CANAL FOOT"),
        r("eurosport1-fr", listOf(Group.SPORT_FR), FRA, "EUROSPORT 1|EUROSPORT", bare = false),
        r("eurosport2-fr", listOf(Group.SPORT_FR), FRA, "EUROSPORT 2", bare = false),
        r("rmc-sport1", listOf(Group.SPORT_FR), FRA, "RMC SPORT 1|RMC SPORT"),
        r("rmc-sport2", listOf(Group.SPORT_FR), FRA, "RMC SPORT 2"),
        r("lequipe", listOf(Group.SPORT_FR), FRA, "L EQUIPE|LEQUIPE|L EQUIPE TV|LA CHAINE L EQUIPE"),
        r("infosport", listOf(Group.SPORT_FR), FRA, "INFOSPORT PLUS|INFOSPORT"),
        // ── Sports en anglais ──
        r("tsn1", listOf(Group.SPORT_EN), CA, "TSN 1|TSN"),
        r("tsn2", listOf(Group.SPORT_EN), CA, "TSN 2"),
        r("tsn3", listOf(Group.SPORT_EN), CA, "TSN 3"),
        r("tsn4", listOf(Group.SPORT_EN), CA, "TSN 4"),
        r("tsn5", listOf(Group.SPORT_EN), CA, "TSN 5"),
        r("sn-ontario", listOf(Group.SPORT_EN), CA, "SPORTSNET ONTARIO|SN ONTARIO|SPORTSNET|SPORTSNET CENTRAL"),
        r("sn-east", listOf(Group.SPORT_EN), CA, "SPORTSNET EAST|SN EAST"),
        r("sn-west", listOf(Group.SPORT_EN), CA, "SPORTSNET WEST|SN WEST"),
        r("sn-pacific", listOf(Group.SPORT_EN), CA, "SPORTSNET PACIFIC|SN PACIFIC"),
        r("sn-one", listOf(Group.SPORT_EN), CA, "SPORTSNET ONE|SPORTSNET 1|SN 1|SN ONE"),
        r("sn-360", listOf(Group.SPORT_EN), CA, "SPORTSNET 360|SN 360"),
        r("sn-world", listOf(Group.SPORT_EN), CA, "SPORTSNET WORLD|SN WORLD"),
        r("espn", listOf(Group.SPORT_EN), NA, "ESPN"),
        r("espn2", listOf(Group.SPORT_EN), NA, "ESPN 2"),
        r("espnu", listOf(Group.SPORT_EN), NA, "ESPNU|ESPN U"),
        r("espnews", listOf(Group.SPORT_EN), NA, "ESPNEWS|ESPN NEWS"),
        r("nfl-network", listOf(Group.SPORT_EN), NA, "NFL NETWORK"),
        r("nhl-network", listOf(Group.SPORT_EN), NA, "NHL NETWORK"),
        r("nba-tv", listOf(Group.SPORT_EN), NA, "NBA TV"),
        r("mlb-network", listOf(Group.SPORT_EN), NA, "MLB NETWORK"),
        r("fs1", listOf(Group.SPORT_EN), NA, "FS 1|FOX SPORTS 1"),
        r("fs2", listOf(Group.SPORT_EN), NA, "FS 2|FOX SPORTS 2"),
        r("cbssn", listOf(Group.SPORT_EN), NA, "CBS SPORTS NETWORK|CBSSN|CBS SPORTS"),
        r("bein-us", listOf(Group.SPORT_EN), US, "BEIN SPORTS|BEIN SPORTS USA|BEIN SPORT", bare = false),
        r("golf", listOf(Group.SPORT_EN), NA, "GOLF CHANNEL|GOLF"),
        r("tennis", listOf(Group.SPORT_EN), NA, "TENNIS CHANNEL"),
        // ── Films et séries en français (France) ──
        r("canal-plus", listOf(Group.FILMS_FR, Group.FRANCE), FRA, "CANAL PLUS"),
        r("canal-cinema", listOf(Group.FILMS_FR), FRA, "CANAL PLUS CINEMA|CANAL PLUS CINEMAS|CANAL CINEMA"),
        r("canal-series", listOf(Group.FILMS_FR), FRA, "CANAL PLUS SERIES|CANAL SERIES"),
        r("cine-premier", listOf(Group.FILMS_FR), FRA, "CINE PLUS PREMIER|CINE PREMIER"),
        r("cine-frisson", listOf(Group.FILMS_FR), FRA, "CINE PLUS FRISSON|CINE FRISSON"),
        r("cine-emotion", listOf(Group.FILMS_FR), FRA, "CINE PLUS EMOTION|CINE EMOTION"),
        r("cine-classic", listOf(Group.FILMS_FR), FRA, "CINE PLUS CLASSIC|CINE CLASSIC"),
        r("cine-famiz", listOf(Group.FILMS_FR), FRA, "CINE PLUS FAMIZ|CINE FAMIZ"),
        r("cine-club", listOf(Group.FILMS_FR), FRA, "CINE PLUS CLUB|CINE CLUB"),
        r("ocs", listOf(Group.FILMS_FR), FRA, "OCS|OCS MAX"),
        r("tcm-fr", listOf(Group.FILMS_FR), FRA, "TCM CINEMA|TCM", bare = false),
        r("paramount-fr", listOf(Group.FILMS_FR), FRA, "PARAMOUNT CHANNEL", bare = false),
        // ── Films et séries en anglais ──
        r("crave1", listOf(Group.FILMS_EN), CA, "CRAVE 1|CRAVE"),
        r("crave2", listOf(Group.FILMS_EN), CA, "CRAVE 2"),
        r("crave3", listOf(Group.FILMS_EN), CA, "CRAVE 3"),
        r("crave4", listOf(Group.FILMS_EN), CA, "CRAVE 4"),
        r("hbo", listOf(Group.FILMS_EN), NA, "HBO|HBO EAST"),
        r("hbo2", listOf(Group.FILMS_EN), NA, "HBO 2|HBO 2 EAST"),
        r("hbo-signature", listOf(Group.FILMS_EN), NA, "HBO SIGNATURE"),
        r("hbo-comedy", listOf(Group.FILMS_EN), NA, "HBO COMEDY"),
        r("hbo-family", listOf(Group.FILMS_EN), NA, "HBO FAMILY"),
        r("hbo-zone", listOf(Group.FILMS_EN), NA, "HBO ZONE"),
        r("cinemax", listOf(Group.FILMS_EN), NA, "CINEMAX|MAX PRIME"),
        r("showtime", listOf(Group.FILMS_EN), NA, "SHOWTIME|PARAMOUNT PLUS WITH SHOWTIME"),
        r("starz", listOf(Group.FILMS_EN), NA, "STARZ"),
        r("mgm-plus", listOf(Group.FILMS_EN), NA, "MGM PLUS|EPIX"),
        r("tmc-us", listOf(Group.FILMS_EN), US, "THE MOVIE CHANNEL|TMC", bare = false),
        r("tcm-us", listOf(Group.FILMS_EN), NA, "TURNER CLASSIC MOVIES|TCM", bare = false),
        r("amc", listOf(Group.FILMS_EN), NA, "AMC", bare = false),
        r("fxm", listOf(Group.FILMS_EN), NA, "FXM|FX MOVIE CHANNEL|FX MOVIES"),
        r("hallmark", listOf(Group.FILMS_EN), NA, "HALLMARK CHANNEL|HALLMARK"),
        r("hallmark-mm", listOf(Group.FILMS_EN), NA, "HALLMARK MOVIES MYSTERIES|HALLMARK MOVIES AND MYSTERIES|HALLMARK MOVIES"),
        r("paramount-network", listOf(Group.FILMS_EN), NA, "PARAMOUNT NETWORK"),
        r("lmn", listOf(Group.FILMS_EN), NA, "LIFETIME MOVIE NETWORK|LMN|LIFETIME MOVIES"),
        // ── Nouvelles ──
        r("cbc-news", listOf(Group.NEWS), CA, "CBC NEWS NETWORK|CBC NEWS|CBC NN"),
        r("ctv-news", listOf(Group.NEWS), CA, "CTV NEWS CHANNEL|CTV NEWS"),
        r("cp24", listOf(Group.NEWS), CA, "CP 24"),
        r("cnn", listOf(Group.NEWS), NA, "CNN|CNN USA"),
        r("fox-news", listOf(Group.NEWS), NA, "FOX NEWS|FOX NEWS CHANNEL"),
        r("msnbc", listOf(Group.NEWS), NA, "MSNBC"),
        r("cnbc", listOf(Group.NEWS), NA, "CNBC"),
        r("bbc-news", listOf(Group.NEWS), UK, "BBC NEWS|BBC WORLD NEWS"),
        r("sky-news", listOf(Group.NEWS), UK, "SKY NEWS"),
        r("bfmtv", listOf(Group.NEWS, Group.FRANCE), FRA, "BFM TV|BFMTV"),
        r("cnews", listOf(Group.NEWS, Group.FRANCE), FRA, "CNEWS|C NEWS"),
        r("franceinfo", listOf(Group.NEWS, Group.FRANCE), FRA, "FRANCEINFO|FRANCE INFO"),
        r("lci", listOf(Group.NEWS, Group.FRANCE), FRA, "LCI"),
        r("france24", listOf(Group.NEWS), FRA, "FRANCE 24"),
        r("euronews-fr", listOf(Group.NEWS), FRA, "EURONEWS", bare = false),
        // ── Jeunesse ──
        r("treehouse", listOf(Group.KIDS), CA, "TREEHOUSE"),
        r("ytv", listOf(Group.KIDS), CA, "YTV"),
        r("teletoon-en", listOf(Group.KIDS), CA, "TELETOON", bare = false, fr = false),
        r("disney-en", listOf(Group.KIDS), NA, "DISNEY CHANNEL", bare = false, fr = false),
        r("disney-junior", listOf(Group.KIDS), NA, "DISNEY JUNIOR", fr = false),
        r("nickelodeon", listOf(Group.KIDS), NA, "NICKELODEON|NICK", fr = false),
        r("cartoon-network", listOf(Group.KIDS), NA, "CARTOON NETWORK", fr = false),
        r("gulli", listOf(Group.KIDS, Group.FRANCE), FRA, "GULLI"),
        r("tiji", listOf(Group.KIDS), FRA, "TIJI"),
        r("canal-j", listOf(Group.KIDS), FRA, "CANAL J"),
        // ── Découverte ──
        r("discovery", listOf(Group.DOCS), NA, "DISCOVERY|DISCOVERY CHANNEL", bare = false),
        r("natgeo", listOf(Group.DOCS), NA, "NATIONAL GEOGRAPHIC|NAT GEO|NATIONAL GEOGRAPHIC CHANNEL", bare = false),
        r("natgeo-wild", listOf(Group.DOCS), NA, "NAT GEO WILD|NATIONAL GEOGRAPHIC WILD", bare = false),
        r("history", listOf(Group.DOCS), NA, "HISTORY|HISTORY CHANNEL", bare = false),
        r("animal-planet", listOf(Group.DOCS), NA, "ANIMAL PLANET", bare = false),
        r("science", listOf(Group.DOCS), NA, "DISCOVERY SCIENCE|SCIENCE CHANNEL|SCIENCE", bare = false),
        r("smithsonian", listOf(Group.DOCS), NA, "SMITHSONIAN CHANNEL|SMITHSONIAN"),
        r("rmc-decouverte", listOf(Group.DOCS, Group.FRANCE), FRA, "RMC DECOUVERTE"),
        r("ushuaia", listOf(Group.DOCS), FRA, "USHUAIA TV|USHUAIA"),
        r("arte", listOf(Group.DOCS, Group.FRANCE), FRA, "ARTE", bare = false),
        // ── France : généralistes ──
        r("tf1", listOf(Group.FRANCE), FRA, "TF 1"),
        r("france2", listOf(Group.FRANCE), FRA, "FRANCE 2"),
        r("france3", listOf(Group.FRANCE), FRA, "FRANCE 3"),
        r("france4", listOf(Group.FRANCE), FRA, "FRANCE 4"),
        r("france5", listOf(Group.FRANCE), FRA, "FRANCE 5"),
        r("m6", listOf(Group.FRANCE), FRA, "M 6"),
        r("c8", listOf(Group.FRANCE), FRA, "C 8"),
        r("w9", listOf(Group.FRANCE), FRA, "W 9"),
        r("tmc-fr", listOf(Group.FRANCE), FRA, "TMC", bare = false),
        r("tfx", listOf(Group.FRANCE), FRA, "TFX"),
        r("nrj12", listOf(Group.FRANCE), FRA, "NRJ 12"),
        r("6ter", listOf(Group.FRANCE), FRA, "6TER|6 TER"),
        r("tf1-sf", listOf(Group.FRANCE, Group.FILMS_FR), FRA, "TF 1 SERIES FILMS|TF 1 SERIES ET FILMS"),
        r("cherie25", listOf(Group.FRANCE), FRA, "CHERIE 25"),
        r("rmc-story", listOf(Group.FRANCE), FRA, "RMC STORY"),
        r("tv5monde", listOf(Group.FRANCE), FRA, "TV5MONDE|TV5 MONDE|TV 5 MONDE"),
        // ── Canada anglais : généralistes ──
        r("cbc", listOf(Group.CANADA_EN), CA, "CBC", regional = true),
        r("ctv", listOf(Group.CANADA_EN), CA, "CTV", regional = true),
        r("ctv2", listOf(Group.CANADA_EN), CA, "CTV 2", regional = true),
        r("global", listOf(Group.CANADA_EN), CA, "GLOBAL|GLOBAL TV", regional = true),
        r("citytv", listOf(Group.CANADA_EN), CA, "CITYTV|CITY TV|CITY", bare = false, regional = true),
        r("cpac", listOf(Group.CANADA_EN), CA, "CPAC"),
    )

    /** Villes et régions qu'une chaîne régionale peut porter en fin de nom (pliées). */
    val regions: Set<String> = setOf(
        "MONTREAL", "QUEBEC", "SHERBROOKE", "TROIS RIVIERES", "SAGUENAY", "GATINEAU", "RIMOUSKI", "CARLETON", "ABITIBI",
        "OTTAWA", "TORONTO", "VANCOUVER", "CALGARY", "EDMONTON", "WINNIPEG", "HALIFAX", "REGINA", "SASKATOON", "MONCTON",
        "ATLANTIC", "MARITIMES", "MONTREAL QC", "BC", "ALBERTA", "MANITOBA", "ONTARIO", "KITCHENER", "LONDON", "WINDSOR",
        "EAST", "WEST",
    )

    /** Région préférée (l'utilisateur est au Québec) : départage deux copies de même qualité. */
    const val PREFERRED_REGION = "MONTREAL"

    fun refsOf(g: Group): List<Ref> = all.filter { g in it.groups }

}
