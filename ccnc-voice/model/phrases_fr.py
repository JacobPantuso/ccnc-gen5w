"""
What a driver says in French for each thing ccNC Voice can do (the ccnc.voice.fr language pack): the same intents as
phrases.py, templates expanded into training sentences (train.py --lang fr) and into the recogniser's phrase list
(grammar.py --lang fr). Brain.java pulls the values back out with its French rules (slotsFr).

Words are written the way Vosk's small French model writes them (vosk-model-small-fr-0.22): accents kept, elided and
hyphenated words as the model has them ("j'ai", "l'air", "pare-brise", "soixante-douze"). grammar.py --lang fr
--check lists any word the model doesn't know. Numbers may be digits here: they're spelt out for the recogniser.

To be checked by a native speaker, preferably in the car: the wording is a careful first pass, not a fluent one.
"""

TEMPS = ["16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "21,5", "22,5", "68", "70", "72",
         "74", "75", "vingt", "vingt et un", "vingt-deux", "vingt-trois", "dix-neuf", "dix-huit", "soixante-dix",
         "soixante-douze", "vingt-deux et demi"]
COLOURS = ["bleu", "rouge", "vert", "violet", "blanc", "jaune", "orange", "rose", "mauve", "bleu océan", "bleu glace",
           "blanc polaire", "blanc lunaire", "vert jade", "rouge soleil levant", "violet aurore", "violet éclair",
           "vert orchidée", "cyan", "bleu ciel"]
PLACES = ["costco", "l'aéroport", "walmart", "123 rue principale", "la station-service la plus proche",
          "starbucks", "chez ma mère", "l'hôpital", "le centre-ville", "la gare", "le centre commercial", "ikea",
          "un café", "le mcdonald's le plus proche", "montréal", "québec", "une pharmacie", "la plage", "la bibliothèque",
          "canadian tire", "un restaurant", "le dentiste", "un stationnement", "un parking", "la tour eiffel",
          "un lave auto", "l'épicerie", "un hôtel", "le gym", "l'école", "la banque", "une station-service", "le musée",
          "la poste", "la mairie", "carrefour", "la pharmacie la plus proche", "45 rue sainte-catherine", "laval",
          "le vieux-port", "la boulangerie", "le marché", "le cinéma"]
# Who or what a request outside ccNC's actions is about ("appelle {f}"): real words here; train.py adds made-up ones.
FILLER = ["jean", "marie", "ma mère", "le bureau", "une pizza", "l'histoire", "les nouvelles", "le hockey", "papa",
          "le président"]
APPS = ["la climatisation", "la clim", "la navigation", "la carte", "les cartes", "les médias", "la musique", "la radio",
        "le téléphone", "la météo", "les réglages", "les paramètres", "la configuration", "l'énergie", "les mémos vocaux",
        "le mémo vocal", "ma musique"]
# the seat named after "siège" ("le siège passager", "le siège du conducteur")
SEATS = ["", "conducteur", "du conducteur", "passager", "du passager", "avant", "arrière", "gauche", "droit",
         "de ma femme", "de mon mari"]
LEVELS = ["", "faible", "moyen", "fort", "au maximum", "au minimum", "niveau un", "niveau deux", "niveau trois",
          "à fond", "sur deux", "sur trois", "un peu"]

I = {}

I["climate.temp_set"] = [
    "règle la température à {t}", "règle la température à {t} degrés", "mets {t} degrés", "mets la température à {t}",
    "température {t}", "{t} degrés", "change la température à {t}", "mets le chauffage à {t}", "je veux {t} degrés",
    "règle le côté {s} à {t}", "mets la température du côté {s} à {t}", "peux-tu mettre {t} degrés",
    "règle l'habitacle à {t}", "climatisation {t} degrés", "monte la température à {t}", "baisse la température à {t}",
    "ajuste la température à {t}", "règle la clim à {t}", "règle le chauffage à {t}", "mets {t} degrés celsius",
    "mets {t} fahrenheit", "passe à {t} degrés", "mets la voiture à {t} degrés", "température à {t}",
    "réglez la température à {t}", "mettez {t} degrés",
]
I["climate.warmer"] = [
    "j'ai froid", "il fait froid ici", "je gèle", "on gèle", "plus chaud", "plus chaud s'il te plaît", "un peu plus chaud",
    "monte le chauffage", "augmente le chauffage", "augmente la température", "monte la température", "réchauffe",
    "réchauffe la voiture", "il fait frisquet", "réchauffe un peu", "chauffe un peu plus", "température plus haute",
    "peux-tu réchauffer", "il fait trop froid", "la voiture est froide", "plus de chauffage", "j'ai un peu froid",
    "j'ai vraiment froid", "je commence à avoir froid", "il fait vraiment froid ici", "il fait tellement froid",
    "on a froid", "fais plus chaud", "réchauffe l'habitacle", "chauffe", "nous avons froid", "j'ai très froid",
    "il fait glacial ici", "un peu de chaleur", "c'est glacial", "plus de chaleur s'il te plaît",
]
I["climate.cooler"] = [
    "j'ai chaud", "il fait chaud ici", "j'ai trop chaud", "plus frais", "plus frais s'il te plaît", "un peu plus frais",
    "baisse le chauffage", "diminue le chauffage", "baisse la température", "diminue la température", "rafraîchis",
    "rafraîchis la voiture", "on étouffe", "il fait une chaleur", "un peu plus frais s'il te plaît", "moins chaud",
    "température plus basse", "peux-tu rafraîchir", "il fait trop chaud", "refroidis la voiture", "moins de chauffage",
    "il fait trop chaud ici", "je transpire", "j'ai un peu chaud", "j'ai vraiment chaud", "je commence à avoir chaud",
    "il fait vraiment chaud ici", "il fait tellement chaud", "on a chaud", "on crève de chaud", "rafraîchis l'habitacle",
    "je crève de chaud", "nous avons chaud", "j'ai très chaud", "je suis trempé de sueur", "je suis en nage",
    "moins de chaleur", "c'est étouffant",
]
I["climate.ac"] = [
    "allume la clim", "allume la climatisation", "clim allumée", "climatisation en marche", "éteins la clim",
    "éteins la climatisation", "coupe la clim", "coupe la climatisation", "mets la clim", "active la climatisation",
    "désactive la climatisation", "arrête la clim", "arrête la climatisation", "démarre la clim", "a c en marche",
    "allume l'air climatisé", "éteins l'air climatisé", "peux-tu allumer la clim", "j'ai besoin de la clim",
    "allumez la climatisation", "climatisation",
]
I["climate.sync"] = [
    "active la synchronisation", "synchronisation", "synchronise la climatisation", "synchronise la température",
    "synchronise les températures", "désactive la synchronisation", "arrête la synchronisation",
    "arrête de synchroniser la température", "mets le passager à ma température", "même température pour tout le monde",
    "synchronise le côté passager", "synchronisation activée", "synchronisation désactivée", "active la synchro",
    "désactive la synchro", "synchro", "la même température partout", "mets la même température des deux côtés",
]
I["climate.driver_only"] = [
    "climatisation conducteur seulement", "conducteur seulement", "active conducteur seulement",
    "désactive conducteur seulement", "la climatisation seulement pour le conducteur", "seulement le conducteur",
    "juste le côté conducteur", "l'air seulement pour le conducteur", "passe en mode conducteur seulement",
    "mode conducteur seul", "conducteur seul", "climatisation juste pour moi", "seulement mon côté",
    "le conducteur uniquement", "climatisation uniquement côté conducteur",
]
I["climate.power"] = [
    "éteins la climatisation et le chauffage", "éteins le chauffage", "coupe le chauffage", "arrête le chauffage",
    "allume le chauffage", "démarre le chauffage", "chauffage allumé", "chauffage éteint", "éteins le climatiseur",
    "allume le climatiseur", "éteins tout", "coupe tout", "éteins la régulation de température",
    "allume la régulation de température", "mets le chauffage en marche", "arrête la ventilation et le chauffage",
    "éteins le contrôle de climat", "allume le contrôle de climat",
]
I["climate.defrost"] = [
    "dégivrage", "dégivrage du pare-brise", "allume le dégivrage", "dégivrage avant", "enlève la buée du pare-brise",
    "le pare-brise est plein de buée", "dégage le pare-brise", "je ne vois rien à travers le pare-brise", "éteins le dégivrage",
    "arrête le dégivrage", "dégivrage arrière", "allume le dégivrage arrière", "il y a de la buée sur les vitres",
    "le pare-brise est plein de buée", "il y a de la buée", "enlève la buée", 
    "il y a de la buée sur le pare-brise", "coupe le dégivrage", "il y a de la buée partout",
    "les vitres sont pleines de buée", "dégivrage des vitres",
]
I["climate.mode"] = [
    "l'air aux pieds", "souffle l'air sur mes pieds", "ventilation aux pieds", "l'air au visage", "l'air sur mon visage",
    "aérateurs vers le visage", "l'air au visage et aux pieds", "visage et pieds", "dirige l'air vers les pieds",
    "l'air vers le plancher", "dirige l'air vers mon visage", "direction de l'air pieds", "direction de l'air visage",
    "change la direction de l'air", "souffle sur mes pieds", "mets l'air au plancher", "l'air au plancher et au pare-brise",
    "pieds et pare-brise", "l'air en haut et en bas", "l'air au visage s'il te plaît", "envoie l'air vers mes pieds",
    "réchauffe mes pieds", "souffle sur mon visage", "passe l'air au plancher", "mode visage", "mode pieds",
    "l'air vers le haut", "l'air vers le bas",
]
I["climate.fan_up"] = [
    "plus de ventilation", "monte la ventilation", "augmente la ventilation", "augmente le ventilateur",
    "ventilation plus forte", "souffle plus fort", "plus d'air", "monte le ventilateur", "ventilateur plus fort",
    "ventilation au maximum", "ventilateur à fond", "j'ai besoin de plus d'air", "accélère le ventilateur",
    "ventilation plus haute",
]
_FR_N = ["un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit"]
# a fan level said outright ("mets la ventilation à cinq"): the climate app sets that level, up or down
I["climate.fan_up"] += [p.format(n) for n in _FR_N
                        for p in ["mets la ventilation à {}", "ventilation {}", "ventilateur à {}", "ventilation niveau {}",
                                  "mets le ventilateur sur {}", "règle la vitesse du ventilateur à {}"]]
I["climate.fan_down"] = [
    "moins de ventilation", "baisse la ventilation", "diminue la ventilation", "baisse le ventilateur",
    "ventilation moins forte", "trop d'air", "moins d'air", "ralentis le ventilateur", "ventilateur moins fort",
    "ventilation au minimum", "le ventilateur est trop bruyant", "ventilation plus basse", "ventilateur plus doux",
    "diminue le ventilateur", "souffle moins", "moins fort le ventilateur",
]
I["climate.fan_down"] += [p.format(n) for n in ["un", "deux", "trois", "quatre"]
                          for p in ["baisse la ventilation à {}", "descends le ventilateur à {}"]]
I["seat.heat"] = [
    "chauffe mon siège", "allume le siège chauffant", "siège chauffant", "réchauffe mon siège", "siège chauffant {l}",
    "allume le chauffage du siège {s}", "chauffage du siège {s} {l}", "allume le siège chauffant {s}",
    "j'ai les fesses froides", "éteins le siège chauffant", "éteins le chauffage du siège {s}", "arrête de chauffer mon siège",
    "chauffe le siège {s}", "chauffage du siège {l}", "mets le siège chauffant {l}", "allume les sièges chauffants",
    "éteins les sièges chauffants", "réchauffe le siège {s}", "mon siège est froid", "monte le chauffage du siège",
    "baisse le chauffage du siège", "siège chauffant {s} {l}", "chauffe les sièges", "coupe le siège chauffant",
]
I["seat.vent"] = [
    "ventilation de mon siège", "allume la ventilation du siège", "siège ventilé", "rafraîchis mon siège", "siège ventilé {l}",
    "allume la ventilation du siège {s}", "ventilation du siège {s} {l}", "allume le siège ventilé {s}",
    "j'ai le dos en sueur", "éteins la ventilation du siège", "éteins le siège ventilé {s}", "arrête de ventiler mon siège",
    "ventilation du siège {s}", "ventilation du siège {l}", "mets le siège ventilé {l}", "allume les sièges ventilés",
    "éteins les sièges ventilés", "mon siège est chaud", "rafraîchis le siège {s}", "ventilation des sièges",
    "refroidis mon siège", "je transpire dans le dos",
]
I["wheel.heat"] = [
    "chauffe le volant", "allume le volant chauffant", "volant chauffant", "réchauffe le volant",
    "volant chauffant allumé", "éteins le volant chauffant", "volant chauffant éteint", "j'ai les mains froides",
    "chauffage du volant", "allume le chauffage du volant", "éteins le chauffage du volant", "le volant est froid",
    "coupe le volant chauffant",
]
I["ambient.color"] = [
    "mets l'éclairage d'ambiance en {c}", "change l'éclairage d'ambiance en {c}", "éclairage d'ambiance {c}",
    "mets les lumières en {c}", "lumière d'ambiance {c}", "change les lumières intérieures en {c}", "ambiance {c}",
    "mets l'ambiance en {c}", "peux-tu mettre les lumières en {c}", "change la couleur des lumières en {c}",
    "je veux des lumières {c}", "lumières {c}", "éclairage {c}", "mets l'éclairage intérieur en {c}",
    "couleur d'ambiance {c}", "change l'éclairage en {c}",
]
I["nav.home"] = [
    "ramène moi à la maison", "emmène moi à la maison", "rentre à la maison", "on rentre à la maison", "à la maison",
    "navigation vers la maison", "itinéraire vers la maison", "comment rentrer à la maison", "conduis-moi à la maison",
    "guide-moi jusqu'à la maison", "je veux rentrer chez moi", "rentrons", "on rentre", "direction la maison",
    "emmène moi chez moi", "ramène moi chez moi", "va à la maison", "maison s'il te plaît",
]
I["nav.work"] = [
    "emmène moi au travail", "navigation vers le travail", "va au travail", "itinéraire vers le travail",
    "conduis-moi au bureau", "emmène moi au bureau", "direction le bureau", "direction le travail", "au travail",
    "au bureau", "je vais au travail", "comment aller au travail", "comment aller au bureau", "on va au boulot",
    "emmène moi au boulot",
]
I["nav.place"] = [
    "emmène moi à {p}", "conduis-moi à {p}", "itinéraire vers {p}", "va à {p}", "navigation vers {p}", "trouve {p}",
    "comment aller à {p}", "allons à {p}", "cherche {p}", "où est {p}", "trouve moi {p}", "je veux aller à {p}",
    "montre-moi {p}", "cherche {p} près d'ici", "y a-t-il {p} près d'ici", "trouve {p} près de moi",
    "guide-moi vers {p}", "amène moi à {p}", "direction {p}", "emmène moi chez {p}", "je voudrais aller à {p}",
    "recherche {p}", "où se trouve {p}",
]
I["nav.charger"] = [
    "trouve une borne de recharge", "trouve une station de recharge", "où est la borne la plus proche",
    "je dois recharger", "emmène moi à une borne", "borne de recharge la plus proche", "trouve une borne rapide",
    "trouve moi un endroit pour recharger", "navigation vers la borne la plus proche",
    "batterie faible trouve une borne", "bornes de recharge près d'ici", "où puis-je recharger",
    "trouve un chargeur", "trouve une recharge rapide", "itinéraire vers une borne de recharge",
    "montre les bornes près d'ici", "où recharger la voiture",
]
I["nav.cancel"] = [
    "annule l'itinéraire", "arrête la navigation", "annule la navigation", "termine l'itinéraire",
    "arrête le guidage", "annule le guidage", "quitte la navigation", "je n'ai plus besoin d'itinéraire",
    "efface la destination", "annule la destination", "arrête de me guider", "fin de la navigation",
    "arrête l'itinéraire",
]
I["query.eta"] = [
    "quand est-ce qu'on arrive", "quand arrivons-nous", "quelle est mon heure d'arrivée", "dans combien de temps on arrive",
    "c'est encore long", "c'est à quelle distance", "à quelle heure on arrive", "on arrive bientôt",
    "combien de kilomètres reste-t-il", "temps jusqu'à destination", "distance jusqu'à destination",
    "il reste combien de temps", "quelle est la prochaine étape", "où dois-je tourner", "quel est le prochain virage",
    "c'est encore loin", "heure d'arrivée", "combien de temps reste-t-il", "quand est-ce que j'arrive",
    "où est-ce que je tourne",
]
I["query.weather"] = [
    "quel temps fait-il", "quelle est la météo", "c'est quoi la météo", "est-ce qu'il va pleuvoir",
    "quelle température fait-il dehors", "il fait froid dehors", "il fait chaud dehors", "météo aujourd'hui",
    "météo demain", "quelles sont les prévisions", "est-ce qu'il va neiger", "ai-je besoin d'un parapluie",
    "il fait comment dehors", "prévisions météo", "quel temps fera-t-il demain", "la météo de ce soir",
    "dis-moi la météo", "quelle est la température dehors", "la météo s'il te plaît", "il fait beau dehors",
    "quelle température fait-il", "il va faire quel temps demain",
]
I["query.time"] = [
    "quelle heure est-il", "il est quelle heure", "dis-moi l'heure", "quelle est la date", "on est quel jour",
    "quel jour sommes-nous", "quelle est la date d'aujourd'hui", "l'heure s'il te plaît", "tu as l'heure",
    "quel jour on est", "c'est quoi la date",
]
I["media.play"] = [
    "joue de la musique", "lecture", "reprends", "reprends la musique", "lance la musique", "mets de la musique",
    "continue la lecture", "remets la musique", "joue la chanson", "continue", "démarre la lecture", "musique",
    "mets la musique",
]
I["media.pause"] = [
    "pause", "mets en pause", "arrête la musique", "arrête la lecture", "tais-toi", "coupe la musique", "pause la musique",
    "mets la musique en pause", "stop la musique", "silence", "éteins la musique", "chut", "arrête la chanson",
]
I["media.next"] = [
    "chanson suivante", "passe", "passe cette chanson", "piste suivante", "joue la chanson suivante", "suivant",
    "change de chanson", "je n'aime pas cette chanson", "passe à la suivante", "une autre chanson",
    "passe à la piste suivante", "la suivante",
]
I["media.previous"] = [
    "chanson précédente", "reviens en arrière", "la chanson d'avant", "piste précédente", "rejoue la dernière chanson",
    "rejoue ça", "recommence la chanson", "reviens à la piste précédente", "précédent", "la précédente",
]
I["app.open"] = [
    "ouvre {a}", "affiche {a}", "va dans {a}", "lance {a}", "ouvre l'application {a}", "montre-moi {a}", "passe à {a}",
    "va sur {a}", "démarre {a}", "je veux {a}", "ouvrez {a}", "affiche moi {a}", "lance l'application {a}",
]
I["ev.condition_on"] = [
    "démarre le pré conditionnement de la batterie", "active le pré conditionnement de la batterie",
    "pré conditionne la batterie", "réchauffe la batterie", "démarre le pré conditionnement", "active le pré conditionnement",
    "prépare la batterie pour la recharge", "démarre le conditionnement de la batterie",
    "active le conditionnement de la batterie", "conditionne la batterie", "chauffe la batterie",
    "préchauffage de la batterie", "pré conditionnement de la batterie", "pré conditionnement", "lance le pré conditionnement",
    "prépare la batterie pour la recharge rapide", "peux-tu pré conditionner la batterie",
    "réchauffe la batterie pour la recharge", "conditionnement de la batterie", "allume le chauffage de la batterie",
    "lance le conditionnement de la batterie",
]
I["ev.condition_off"] = [
    "arrête le pré conditionnement", "arrête le pré conditionnement de la batterie",
    "désactive le pré conditionnement de la batterie", "désactive le pré conditionnement", "annule le pré conditionnement",
    "annule le pré conditionnement de la batterie", "pré conditionnement désactivé", "arrête de réchauffer la batterie",
    "arrête de chauffer la batterie", "arrête le conditionnement de la batterie",
    "désactive le conditionnement de la batterie", "ne pré conditionne pas la batterie", "éteins le chauffage de la batterie",
    "coupe le pré conditionnement", "stop le pré conditionnement",
]
I["chat.hello"] = ["bonjour", "salut", "allô", "coucou", "bonsoir", "salut toi", "bonjour à toi", "hé", "bonjour bonjour"]
I["chat.thanks"] = ["merci", "merci beaucoup", "merci bien", "super merci", "parfait merci", "génial merci", "bravo",
                    "bien joué", "c'est parfait", "merci mille fois", "ok merci", "c'est gentil", "merci",
                    "merci", "merci", "merci beaucoup"]
I["chat.help"] = ["qu'est-ce que tu sais faire", "aide", "qu'est-ce que je peux dire", "comment ça marche",
                  "que peux-tu faire", "qu'est-ce que tu fais", "donne-moi des exemples", "quelles commandes existent",
                  "comment ça fonctionne", "aide-moi"]
I["chat.cancel"] = ["laisse tomber", "annule", "oublie ça", "rien", "stop", "non", "ferme", "va-t'en", "c'est tout",
                    "ça ira", "quitte", "non merci", "c'est bon", "rien du tout"]
# Things nobody asked ccNC to do: the model learns a place for them, so they don't land on the nearest action.
I["other"] = [
    "raconte-moi une blague", "qui a gagné le match hier soir", "quel est le sens de la vie",
    "quelle est la hauteur de la tour eiffel", "envoie un message à jean", "appelle ma mère", "lis mes messages",
    "quelle est la capitale de la france", "commande une pizza", "réserve une table pour deux",
    "quel est le cours de l'action apple", "traduis bonjour en anglais", "mets une alarme à sept heures",
    "rappelle-moi d'acheter du lait", "quel âge a le président", "raconte-moi une histoire", "qu'est-ce qu'il y a à mon agenda",
    "qui es-tu", "es-tu vivant", "verrouille les portes", "ouvre le coffre", "ouvre le toit ouvrant", "klaxonne",
    "allume les phares", "quelle est la pression des pneus", "quelle est mon autonomie", "combien font quinze fois sept",
    "euh", "hum", "bof", "ouais", "quoi", "hein", "je pense", "peut-être plus tard",
    # near misses: other controls, volume, the screen, negations
    "monte le volume", "augmente le volume", "baisse le volume", "diminue le volume", "baisse la radio", "monte la radio",
    "plus fort", "moins fort s'il te plaît", "coupe le son", "éteins l'écran", "écran éteint", "éteins l'affichage",
    "augmente la luminosité", "baisse la luminosité de l'écran", "ferme-la", "je n'ai pas froid", "je n'ai pas chaud",
    "il ne fait pas froid", "il ne fait pas trop chaud", "ne mets pas le chauffage", "laisse la température",
    "la température est bien", "ça va", "laisse le chauffage", "éteins les lumières", "allume les essuie-glaces",
    "éteins le moteur", "démarre la voiture", "à quelle vitesse je roule", "quelle est la limite de vitesse",
    "quel est le niveau de la batterie", "allume les feux de route",
    # requests about someone or something ccNC can't act on: {f} is a name or topic
    "appelle {f}", "écris à {f}", "envoie un message à {f}", "qui est {f}", "comment s'écrit {f}", "que veut dire {f}",
    "rappelle-moi d'appeler {f}", "envoie un courriel à {f}", "mets un podcast sur {f}", "trouve un podcast sur {f}",
    # lost things aren't places to search for
    "trouve mon téléphone", "où est ma voiture", "où sont mes clés", "où est-ce que je me suis garé", "trouve mes clés",
    "où est mon portefeuille",
    "ferme le toit ouvrant", "ouvre le pare-soleil", "ferme le pare-soleil",
]
I["nav.place"] += ["trouve une pizzeria", "trouve un café", "trouve un restaurant de burgers", "trouve un restaurant de sushis"]

# windows (the body control module's window command; ccNC Voice Windows.java)
I["window.open"] = [
    "ouvre ma fenêtre", "ouvre la fenêtre", "baisse ma vitre", "baisse la vitre", "descends la vitre",
    "laisse la fenêtre entrouverte", "ma vitre entrouverte", "ouvre un peu la fenêtre", "ouvre ma fenêtre un peu",
    "ouvre ma fenêtre à moitié", "ouvre la fenêtre du passager", "baisse la vitre du passager",
    "ouvre les fenêtres arrière", "ouvre toutes les fenêtres", "baisse toutes les vitres", "baisse les vitres",
    "ouvre les fenêtres", "ouvre les vitres", "fenêtres ouvertes", "ouvre les fenêtres avant", "ouvre la fenêtre arrière gauche",
    "ouvre la fenêtre arrière droite", "baisse les vitres à moitié", "la fenêtre du passager entrouverte",
    "fais entrer de l'air frais", "ouvre un peu les fenêtres", "les fenêtres entrouvertes", "ouvre la fenêtre du conducteur",
    "ouvre la fenêtre derrière moi", "ouvre la vitre du conducteur", "baisse la vitre avant",
]
I["window.close"] = [
    "ferme ma fenêtre", "ferme la fenêtre", "remonte ma vitre", "remonte la vitre", "monte la vitre",
    "ferme la fenêtre du passager", "ferme les fenêtres arrière", "ferme toutes les fenêtres", "remonte toutes les vitres",
    "remonte les vitres", "ferme les vitres", "ferme les fenêtres", "fenêtres fermées", "ferme les fenêtres avant",
    "ferme la fenêtre arrière gauche", "ferme la fenêtre du conducteur", "remonte la vitre du conducteur",
    "ferme la vitre", "ferme la fenêtre arrière droite",
]
I["query.windows"] = [
    "mes fenêtres sont-elles fermées", "les fenêtres sont-elles ouvertes", "y a-t-il une fenêtre ouverte",
    "ai-je laissé une fenêtre ouverte", "est-ce que les fenêtres sont fermées", "est-ce qu'une fenêtre est ouverte",
    "quelles fenêtres sont ouvertes", "vérifie les fenêtres", "est-ce que ma fenêtre est ouverte",
    "les vitres sont-elles fermées", "est-ce que les vitres sont ouvertes", "est-ce que la fenêtre du passager est ouverte",
    "y a-t-il des fenêtres ouvertes",
]

# ---- 1.0.1: plus de façons de le dire ----
I["seat.heat"] += [
    "allume les sièges chauffants avant", "chauffe les sièges avant", "mets les sièges chauffants avant {l}",
    "règle les sièges chauffants sur {l}", "monte le chauffage de mon siège", "baisse le chauffage de mon siège",
    "chauffe les deux sièges", "allume le chauffage des sièges", "éteins le chauffage des sièges",
]
I["seat.vent"] += [
    "allume les sièges ventilés avant", "rafraîchis les sièges avant", "règle la ventilation des sièges sur {l}",
    "monte la ventilation de mon siège", "baisse la ventilation de mon siège", "rafraîchis les deux sièges",
]

# ---- 1.0.1: suites (FollowUp.java): une phrase qui dépend de la commande d'avant ----
I["follow"] = [
    "plus fort", "plus haut", "encore", "encore un peu", "un peu plus", "monte le", "monte la", "monte encore", "augmente",
    "augmente le", "plus", "encore plus", "moins", "moins fort", "un peu moins", "encore moins", "baisse le", "baisse la",
    "baisse encore", "diminue", "diminue le", "trop fort", "c'est trop", "éteins le", "éteins la", "éteins ça",
    "arrête ça", "coupe le", "coupe ça", "allume la", "rallume la",
    "au maximum", "au minimum", "moyen", "faible", "fort", "niveau {n}", "mets le au maximum",
    "et le passager", "le passager aussi", "pour le passager", "pareil pour le passager", "aussi pour le passager",
    "et moi", "moi aussi", "pareil pour moi", "et le conducteur", "l'autre", "l'autre aussi", "l'autre côté",
    "l'autre siège", "l'autre vitre", "les deux", "tous les deux", "pour nous deux", "seulement le passager",
    "juste le passager", "seulement moi", "ferme la", "referme la", "ferme les", "remonte la", "ouvre la",
    "ouvre les", "rouvre la", "baisse la à moitié", "à moitié", "à mi-hauteur", "juste un peu",
    "complètement", "ouvre la complètement", "ouvre la un peu plus",
]

I["climate.temp_set"] += ["mets le chauffage à {t} degrés", "mets la clim sur {t}", "règle le chauffage sur {t}",
                          "mets la température sur {t}", "monte le côté {s} à {t}"]
I["other"] += ["ouvre le coffre", "ferme le coffre", "ouvre la porte", "ouvre le toit ouvrant", "ouvre la trappe"]
I["follow"] += ["mets le au niveau {n}", "rallume", "rallume le chauffage"]
# a window closed or opened again, said short: weighted up (it was below the bar to act)
I["follow"] += ["ferme la", "ouvre la", "remonte la", "referme la", "ferme la s'il te plaît"] * 3
I["other"] += ["ouvre le hayon", "ferme le hayon", "ouvre le réservoir", "ouvre la boîte à gants", "ferme le capot",
               "ouvre le coffre arrière", "ouvre la trappe à essence", "ouvre le toit"] * 2
