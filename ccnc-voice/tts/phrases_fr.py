#!/usr/bin/env python3
"""
The French replies ccNC Voice can say that are known ahead of time (the ccnc.voice.fr pack), one per line, for
tts/prerender.py --lang fr: said by Kokoro's French voice ("ff_siwis") on the computer at build time. Keep it in step
with the French replies (VoiceText.t(..., "…")) in Act.java, Windows.java, VoiceOverlay.java and the ccNC apps'
VoiceReceivers. A reply missing here is shown but not said.

Times, dates, distances and the weather are said in pieces (Act.java: Answer.say, each piece marked off with |), in
French order: "Il est|17 h 42.", "Nous sommes le|lundi|15 décembre.", "Vous arriverez à|17 h 42. Il reste|12|kilomètres.",
"Il fait|moins 2 degrés. Couvert. Risque de pluie de 60 pour cent.", "Demain. Couvert. Maximum de|5 degrés."

To be checked by a native speaker, preferably in the car.
"""

FIXED = """
Désolé, je n'ai pas compris.
Désolé, je ne sais pas encore faire ça.
Quelle couleur voulez-vous?
Que dois-je changer?
Quel siège?
Quelle vitre?
Où voulez-vous aller?
Bonjour! Que puis-je faire?
Avec plaisir.
Essayez «chauffe mon siège», «ramène-moi à la maison» ou «mets les lumières en bleu».
Ça n'a pas marché.
C'est fait.
Quelle application?
Cette application n'est pas installée.
Ça ne s'est pas ouvert.
Je n'ai pas encore d'heure d'arrivée.
Vous êtes arrivé.
Aucun itinéraire en cours.
La météo n'est pas disponible pour le moment.
Il faut la dernière version de ccNC Climate.
Il faut la dernière version de ccNC Ambient Light.
Il faut la dernière version de ccNC Navigation.
Il faut la dernière version de ccNC Setup.
La climatisation n'a pas répondu.
La configuration n'a pas répondu.
L'éclairage d'ambiance n'a pas répondu.
La navigation n'a pas répondu.
La reconnaissance vocale n'est pas disponible.
Le micro n'est pas disponible.
Je n'ai pas compris.
Voice a besoin du micro.
Voice n'est pas disponible.
Le contrôle du véhicule est désactivé dans ccNC Climate.
Je ne peux pas régler la température arrière.
La climatisation de cette voiture se règle avec ses boutons.
Quelle température voulez-vous?
Je n'ai pas pu lire la température de la voiture, je ne l'ai donc pas changée.
J'ai monté la température.
J'ai baissé la température.
J'ai monté la température du passager.
J'ai baissé la température du passager.
J'ai allumé l'air climatisé.
J'ai éteint l'air climatisé.
Cette voiture n'a qu'une température pour tous.
J'ai activé la synchronisation. Le côté passager suit le vôtre.
J'ai désactivé la synchronisation.
Cette voiture n'a pas le mode conducteur seul.
J'ai réglé la climatisation sur le conducteur seul.
J'ai désactivé le mode conducteur seul.
J'ai allumé la climatisation, en mode Auto.
J'ai éteint la climatisation.
Je ne peux pas régler le dégivrage arrière.
J'ai activé le dégivrage avant.
J'ai désactivé le dégivrage avant.
Où voulez-vous l'air : visage, pieds ou les deux?
Où voulez-vous l'air plutôt?
J'ai dirigé l'air vers votre visage.
J'ai dirigé l'air vers votre visage et vos pieds.
J'ai dirigé l'air vers vos pieds.
J'ai dirigé l'air vers vos pieds et le pare-brise.
J'ai dirigé l'air vers le pare-brise.
J'ai monté la ventilation.
J'ai baissé la ventilation.
La ventilation est déjà éteinte.
Je ne sais pas encore faire ça avec la climatisation.
La voiture a refusé.
J'ai éteint la ventilation de votre siège.
J'ai éteint le chauffage de votre siège.
Cette voiture n'a pas de volant chauffant.
J'ai allumé le volant chauffant.
J'ai éteint le volant chauffant.
L'éclairage d'ambiance n'a pas répondu.
La couleur de l'éclairage d'ambiance de cette voiture ne se change pas ici.
Cette couleur n'est pas offerte par la voiture.
L'application de navigation n'est pas disponible.
L'adresse du domicile n'est pas définie dans ccNC Navigation.
L'adresse du travail n'est pas définie dans ccNC Navigation.
L'itinéraire n'a pas démarré.
Je vous ramène à la maison.
Je vous emmène au travail.
La carte ne s'est pas ouverte.
J'ai annulé l'itinéraire.
Je ne sais pas encore faire ça avec la navigation.
Je n'ai pas trouvé de borne à proximité.
Je vous emmène vers la borne la plus proche.
J'ai arrêté le préconditionnement de la batterie.
Le préconditionnement de la batterie n'est pas activé.
Le préconditionnement de la batterie est déjà activé.
Le mode de conditionnement de la batterie est désactivé dans la configuration.
Allumez d'abord la voiture.
J'ai demandé le préconditionnement à la voiture. Il peut falloir environ 2 minutes.
Je ne sais pas encore faire ça avec la configuration.
La voiture doit être allumée pour bouger les vitres.
Les vitres arrière ne bougent qu'avec leurs boutons.
Je ne peux pas commander les vitres.
Toutes les vitres sont fermées.
Toutes les vitres sont ouvertes.
Certaines vitres sont ouvertes.
"""

# the car's own colour names, as it reports them (English on the units seen so far)
COLOURS = ["Polar White", "Moon White", "Ice Blue", "Ocean Blue", "Jade Green", "Orchid Green", "Freesia Yellow",
           "Sunrise Red", "Aurora Purple", "Lightning Violet", "Red", "Orange", "Yellow", "Green", "Blue", "Purple",
           "White", "Pink"]

# Windows.nom()
VITRES = ["votre vitre", "la vitre du passager", "les vitres avant", "les vitres arrière", "la vitre arrière gauche",
          "la vitre arrière droite", "toutes les vitres"]

# Act.CONDITION_FR, each once
CONDITIONS = ["Dégagé", "Quelques nuages", "Nuages épars", "Couvert", "Nuageux, puis éclaircies", "Dégagé, puis nuageux",
              "Averses", "Pluie", "Pluie, puis éclaircies", "Neige", "Neige, puis éclaircies", "Grésil",
              "Grésil, puis éclaircies", "Orages", "Brumeux"]


def temps():
    # every region's range (TempRange): 59-90 F, 15.5-32 C, as a French reply writes them ("21,5°")
    out = ["LO", "HI"] + ["%d°" % f for f in range(59, 91)]
    c = 15.5
    while c <= 32.0:
        out.append(("%d°" % c) if c == int(c) else ("%.1f°" % c).replace(".", ","))
        c += 0.5
    return out


def main():
    lines = [l for l in FIXED.strip().splitlines() if l.strip()]
    for whose in ("", " du passager"):
        for t in temps():
            lines.append("J'ai réglé la température%s à %s." % (whose, t))
            for d in ("monté", "baissé"):
                lines.append("J'ai %s la température%s à %s." % (d, whose, t))
    for n in range(1, 9):
        lines.append("J'ai réglé la ventilation à %d." % n)
        lines.append("J'ai réglé la ventilation à %d et désactivé le mode Auto." % n)
    for de in ("de votre siège", "du siège passager", "des sièges avant", "des sièges arrière"):
        for quoi in ("le chauffage", "la ventilation"):
            lines.append("J'ai éteint %s %s." % (quoi, de))
            for lv in ("faible", "moyen", "élevé"):
                lines.append("J'ai réglé %s %s sur %s." % (quoi, de, lv))
    for adj in (("chauffant", "chauffants"), ("ventilé", "ventilés")):
        lines.append("Ce siège n'est pas %s." % adj[0])
        lines.append("Ces sièges ne sont pas %s." % adj[1])
    for lv in ("faible", "moyen"):
        lines.append("J'ai baissé le chauffage de votre siège au niveau %s." % lv)
    for v in VITRES:
        lines.append("Je ferme %s." % v)
        lines.append("J'ouvre %s." % v)
        lines.append("J'ouvre %s à moitié." % v)
        lines.append("J'entrouvre %s." % v)
        lines.append("Je n'ai pas pu ouvrir %s." % v)
        plural = v.startswith("les") or v.startswith("toutes")
        lines.append("%s %s." % (v[0].upper() + v[1:], "sont ouvertes" if plural else "est ouverte"))
    for c in COLOURS:
        lines.append("J'ai réglé l'éclairage d'ambiance sur %s." % c)
    # the pieces (Act.timeFr, etaFr, describeFr)
    lines += ["Il est", "Nous sommes le", "Vous arriverez à", "Il reste", "Vous êtes à", "Dans", "Il fait", "Demain.",
              "Maximum de", "Minimum de"]
    for h in range(24):
        for m in range(60):
            lines.append("%d h %02d." % (h, m))
    days = [31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
    for i, mois in enumerate(["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre",
                              "octobre", "novembre", "décembre"]):
        for d in range(1, days[i] + 1):
            lines.append("%s %s." % ("1er" if d == 1 else d, mois))
    lines += ["lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"]
    # CarPlay's distance left / to the next turn: whole numbers, and tenths below 20 (with a comma)
    lines += [str(n) for n in range(1000)]
    lines += ["%d,%d" % (n, t) for n in range(20) for t in range(10)]
    for u in ("kilomètres", "milles", "mètres", "verges", "pieds"):
        lines += [u + ".", u + ","]
    for t in range(-60, 131):
        lines.append(("moins %d" % -t if t < 0 else "%d" % t) + (" degré." if abs(t) < 2 else " degrés."))
    for c in CONDITIONS:
        lines.append(c + ".")
    for n in range(40, 101):
        lines.append("Risque de pluie de %d pour cent." % n)
    seen = set()
    for l in lines:
        if l not in seen:
            seen.add(l)
            print(l)


if __name__ == "__main__":
    main()
