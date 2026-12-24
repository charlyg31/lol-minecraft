package fr.lolmc.champion.skin;

import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

/**
 * Variantes des champions ajoutés après les 20 premiers : deux par champion, une ligne chacun.
 * Format : {@code champion | thème=nom | thème=nom}. Le thème sert d'identifiant, de nom de
 * fichier ({@code skins/<champion>_<thème>.png}) et de permission ({@code lolmc.skin.<champion>.<thème>}).
 */
final class SkinVariants {

    private SkinVariants() {}

    private static final String LINES = """
            aatrox | hiver=Souffleur d'hiver | printemps=Souffleur du printemps
            ambessa | braise=Fauconnière de braise | royal=Fauconnière royale
            camille | printemps=Patineuse du printemps | automne=Patineuse d'automne
            chogath | printemps=Boulanger du printemps | automne=Boulanger d'automne
            drmundo | royal=Apothicaire royal | tempete=Apothicaire de la tempête
            fiora | corail=Danseuse des coraux | cristal=Danseuse de cristal
            gangplank | hiver=Primeur d'hiver | automne=Primeur d'automne
            gnar | braise=Petit campeur de braise | tempete=Petit campeur de la tempête
            gwen | nuit=Modiste de la nuit étoilée | cristal=Modiste de cristal
            illaoi | braise=Plongeuse de braise | automne=Plongeuse d'automne
            irelia | braise=Jongleuse de braise | corail=Jongleuse des coraux
            jax | nuit=Allumeur de la nuit étoilée | automne=Allumeur d'automne
            jayce | printemps=Électricien du printemps | tempete=Électricien de la tempête
            ksante | royal=Tailleur royal | cristal=Tailleur de cristal
            kayle | hiver=Vitrailliste d'hiver | corail=Vitrailliste des coraux
            kennen | braise=Coursier de braise | automne=Coursier d'automne
            kled | nuit=Garde-chasse de la nuit étoilée | tempete=Garde-chasse de la tempête
            mordekaiser | printemps=Sonneur du printemps | cristal=Sonneur de cristal
            olaf | hiver=Bûcheron d'hiver | corail=Bûcheron des coraux
            ornn | braise=Potier de braise | automne=Potier d'automne
            poppy | nuit=Charpentière de la nuit étoilée | tempete=Charpentière de la tempête
            quinn | printemps=Ornithologue du printemps | cristal=Ornithologue de cristal
            renekton | hiver=Cuisinier d'hiver | royal=Cuisinier royal
            riven | braise=Archéologue de braise | corail=Archéologue des coraux
            rumble | nuit=Mécanicien de la nuit étoilée | automne=Mécanicien d'automne
            sett | printemps=Haltérophile du printemps | tempete=Haltérophile de la tempête
            shen | royal=Maître de thé royal | cristal=Maître de thé de cristal
            singed | hiver=Ramoneur d'hiver | automne=Ramoneur d'automne
            sion | braise=Démolisseur de braise | tempete=Démolisseur de la tempête
            tahmkench | nuit=Maître d'hôtel de la nuit étoilée | cristal=Maître d'hôtel de cristal
            teemo | hiver=Cueilleur d'hiver | printemps=Cueilleur du printemps
            trundle | braise=Glacier de braise | royal=Glacier royal
            tryndamere | nuit=Rugbyman de la nuit étoilée | corail=Rugbyman des coraux
            urgot | printemps=Foreur du printemps | automne=Foreur d'automne
            volibear | hiver=Chasseur d'hiver | nuit=Chasseur de la nuit étoilée
            yorick | corail=Spéléologue des coraux | cristal=Spéléologue de cristal
            zaahen | royal=Moissonneur royal | cristal=Moissonneur de cristal
            belveth | braise=Océanographe de braise | royal=Océanographe royale
            briar | nuit=Confiseuse de la nuit étoilée | corail=Confiseuse des coraux
            diana | printemps=Astronome du printemps | cristal=Astronome de cristal
            ekko | royal=Radioman royal | tempete=Radioman de la tempête
            elise | corail=Dentellière des coraux | cristal=Dentellière de cristal
            evelynn | hiver=Chanteuse d'hiver | automne=Chanteuse d'automne
            fiddlesticks | braise=Fermier de braise | tempete=Fermier de la tempête
            gragas | nuit=Sommelier de la nuit étoilée | cristal=Sommelier de cristal
            graves | hiver=Détective d'hiver | royal=Détective royal
            hecarim | braise=Jockey de braise | corail=Jockey des coraux
            ivern | royal=Fleuriste royal | cristal=Fleuriste de cristal
            jarvaniv | printemps=Porte-étendard du printemps | tempete=Porte-étendard de la tempête
            kayn | royal=Meunier royal | cristal=Meunier de cristal
            khazix | hiver=Entomologue d'hiver | corail=Entomologue des coraux
            kindred | braise=Conteuse de braise | automne=Conteuse d'automne
            lillia | nuit=Rêveuse de la nuit étoilée | tempete=Rêveuse de la tempête
            naafiri | printemps=Bergère du printemps | cristal=Bergère de cristal
            nidalee | hiver=Guide d'hiver | corail=Guide des coraux
            nocturne | braise=Veilleur de braise | automne=Veilleur d'automne
            nunu | braise=Sculpteur de braise | automne=Sculpteur d'automne
            rammus | printemps=Pilote de bobsleigh du printemps | cristal=Pilote de bobsleigh de cristal
            reksai | hiver=Géologue d'hiver | royal=Géologue royale
            rengar | braise=Coiffeur de braise | corail=Coiffeur des coraux
            sejuani | nuit=Conductrice de la nuit étoilée | corail=Conductrice des coraux
            shaco | printemps=Magicien du printemps | tempete=Magicien de la tempête
            shyvana | royal=Volcanologue royale | tempete=Volcanologue de la tempête
            skarner | corail=Joaillier des coraux | tempete=Joaillier de la tempête
            udyr | braise=Moine de braise | tempete=Moine de la tempête
            vi | nuit=Boxeuse de la nuit étoilée | cristal=Boxeuse de cristal
            viego | hiver=Pianiste d'hiver | printemps=Pianiste du printemps
            wukong | braise=Acrobate de braise | royal=Acrobate royal
            xinzhao | nuit=Danseur de la nuit étoilée | corail=Danseur des coraux
            zac | printemps=Peintre du printemps | automne=Peintre d'automne
            ahri | royal=Actrice royale | tempete=Actrice de la tempête
            akali | corail=Tagueuse des coraux | cristal=Tagueuse de cristal
            akshan | hiver=Grimpeur d'hiver | printemps=Grimpeur du printemps
            anivia | braise=Danseuse de braise | royal=Danseuse royale
            aurelionsol | nuit=Astronaute de la nuit étoilée | corail=Astronaute des coraux
            aurora | printemps=Libraire du printemps | automne=Libraire d'automne
            azir | royal=Sableur royal | tempete=Sableur de la tempête
            brand | hiver=Pompier d'hiver | automne=Pompier d'automne
            cassiopeia | hiver=Charmeuse d'hiver | automne=Charmeuse d'automne
            corki | braise=Pilote postal de braise | tempete=Pilote postal de la tempête
            fizz | nuit=Maître-nageur de la nuit étoilée | cristal=Maître-nageur de cristal
            galio | hiver=Gardien d'hiver | royal=Gardien royal
            heimerdinger | braise=Inventeur de braise | corail=Inventeur des coraux
            hwei | nuit=Calligraphe de la nuit étoilée | automne=Calligraphe d'automne
            karthus | printemps=Chef du printemps | tempete=Chef de la tempête
            kassadin | royal=Plombier royal | cristal=Plombier de cristal
            katarina | hiver=Lanceuse d'hiver | corail=Lanceuse des coraux
            leblanc | braise=Fabricante de braise | automne=Fabricante d'automne
            lissandra | braise=Marchande de braise | corail=Marchande des coraux
            locke | printemps=Serrurier du printemps | cristal=Serrurier de cristal
            lux | hiver=Photographe d'hiver | corail=Photographe des coraux
            malzahar | braise=Diseur de braise | automne=Diseur d'automne
            mel | braise=Orfèvre de braise | corail=Orfèvre des coraux
            neeko | printemps=Coloriste du printemps | cristal=Coloriste de cristal
            orianna | hiver=Danseuse d'hiver | royal=Danseuse royale
            qiyana | corail=Reine du carnaval des coraux | cristal=Reine du carnaval de cristal
            ryze | nuit=Archiviste de la nuit étoilée | automne=Archiviste d'automne
            swain | printemps=Joueur d'échecs du printemps | tempete=Joueur d'échecs de la tempête
            sylas | royal=Maillonneur royal | cristal=Maillonneur de cristal
            syndra | hiver=Souffleuse d'hiver | automne=Souffleuse d'automne
            taliyah | braise=Tisserande de braise | tempete=Tisserande de la tempête
            talon | nuit=Funambule de la nuit étoilée | cristal=Funambule de cristal
            twistedfate | hiver=Croupier d'hiver | printemps=Croupier du printemps
            velkoz | braise=Opticien de braise | royal=Opticien royal
            vex | nuit=Pluviologue de la nuit étoilée | corail=Pluviologue des coraux
            viktor | printemps=Horticulteur du printemps | automne=Horticulteur d'automne
            vladimir | royal=Vigneron royal | tempete=Vigneron de la tempête
            xerath | corail=Météorologue des coraux | cristal=Météorologue de cristal
            yone | hiver=Porteur d'hiver | printemps=Porteur du printemps
            ziggs | braise=Percussionniste de braise | royal=Percussionniste royal
            zoe | braise=Astrologue de braise | tempete=Astrologue de la tempête
            alistar | printemps=Laitier du printemps | automne=Laitier d'automne
            bard | royal=Accordeur royal | tempete=Accordeur de la tempête
            braum | corail=Sauveteur des coraux | cristal=Sauveteur de cristal
            karma | hiver=Professeure d'hiver | automne=Professeure d'automne
            lulu | braise=Marionnettiste de braise | tempete=Marionnettiste de la tempête
            maokai | nuit=Sabotier de la nuit étoilée | cristal=Sabotier de cristal
            milio | hiver=Crêpier d'hiver | royal=Crêpier royal
            nami | braise=Sauveteuse de braise | corail=Sauveteuse des coraux
            nautilus | nuit=Docker de la nuit étoilée | automne=Docker d'automne
            pantheon | printemps=Pâtissier du printemps | tempete=Pâtissier de la tempête
            pyke | royal=Mareyeur royal | cristal=Mareyeur de cristal
            rakan | hiver=Danseur d'hiver | corail=Danseur des coraux
            rell | braise=Maréchale-ferrante de braise | automne=Maréchale-ferrante d'automne
            renata | nuit=Banquière de la nuit étoilée | tempete=Banquière de la tempête
            senna | printemps=Conductrice du printemps | cristal=Conductrice de cristal
            seraphine | hiver=Fanfariste d'hiver | corail=Fanfariste des coraux
            sona | braise=Luthière de braise | automne=Luthière d'automne
            soraka | hiver=Herboriste d'hiver | automne=Herboriste d'automne
            taric | braise=Minéralogiste de braise | automne=Minéralogiste d'automne
            thresh | hiver=Lampiste d'hiver | royal=Lampiste royal
            yuumi | braise=Relieuse de braise | corail=Relieuse des coraux
            zilean | nuit=Facteur de la nuit étoilée | automne=Facteur d'automne
            zyra | nuit=Botaniste de la nuit étoilée | automne=Botaniste d'automne
            aphelios | royal=Imprimeur royal | cristal=Imprimeur de cristal
            caitlyn | hiver=Géomètre d'hiver | automne=Géomètre d'automne
            draven | braise=Animateur télé de braise | tempete=Animateur télé de la tempête
            ezreal | nuit=Cartographe de la nuit étoilée | cristal=Cartographe de cristal
            jhin | hiver=Décorateur d'hiver | printemps=Décorateur du printemps
            kaisa | braise=Apnéiste de braise | royal=Apnéiste royale
            kalista | nuit=Lavandière de la nuit étoilée | corail=Lavandière des coraux
            kogmaw | printemps=Limonadier du printemps | automne=Limonadier d'automne
            lucian | royal=Trompettiste royal | tempete=Trompettiste de la tempête
            nilah | corail=Fontainière des coraux | cristal=Fontainière de cristal
            samira | hiver=Cascadeuse d'hiver | printemps=Cascadeuse du printemps
            smolder | nuit=Cracheur de la nuit étoilée | corail=Cracheur des coraux
            tristana | nuit=Batteuse de la nuit étoilée | corail=Batteuse des coraux
            twitch | printemps=Éboueur du printemps | automne=Éboueur d'automne
            varus | royal=Archetier royal | tempete=Archetier de la tempête
            vayne | corail=Restauratrice des coraux | cristal=Restauratrice de cristal
            xayah | hiver=Couturière d'hiver | automne=Couturière d'automne
            yunara | braise=Jardinière zen de braise | tempete=Jardinière zen de la tempête
            zeri | nuit=Livreuse de la nuit étoilée | cristal=Livreuse de cristal
            """;

    static List<ChampionSkin> all() {
        List<ChampionSkin> out = new ArrayList<>();
        for (String line : LINES.split("\n")) {
            String[] part = line.trim().split(" \\| ");
            for (int i = 1; i < part.length; i++) {
                int eq = part[i].indexOf('=');
                String theme = part[i].substring(0, eq);
                out.add(new ChampionSkin(theme, part[0], part[i].substring(eq + 1), i, icon(theme),
                        "lolmc.skin." + part[0] + "." + theme));
            }
        }
        return out;
    }

    private static Material icon(String theme) {
        return switch (theme) {
            case "hiver" -> Material.PACKED_ICE;
            case "braise" -> Material.MAGMA_CREAM;
            case "nuit" -> Material.NETHER_STAR;
            case "printemps" -> Material.PINK_PETALS;
            case "royal" -> Material.GOLD_INGOT;
            case "corail" -> Material.TUBE_CORAL;
            case "automne" -> Material.HONEYCOMB;
            case "tempete" -> Material.LIGHTNING_ROD;
            case "cristal" -> Material.AMETHYST_SHARD;
            default -> Material.LEATHER_CHESTPLATE;
        };
    }
}
