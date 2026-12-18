#!/usr/bin/env python3
"""
The Spanish replies ccNC Voice can say that are known ahead of time (the ccnc.voice.es pack), one per line, for
tts/prerender.py --lang es: said by Kokoro's Spanish voice ("ef_dora") on the computer at build time. Latin American
Spanish, informal "tú". Keep it in step with the Spanish replies (lang/es/pairs.txt, then VoiceText) in Act.java,
Windows.java, VoiceOverlay.java and the ccNC apps' VoiceReceivers. A reply missing here is shown but not said.

Times, dates, distances and the weather are said in pieces (Act.java: Answer.say, each piece marked off with |), in
Spanish order: "Son las|5:42 p. m.", "Hoy es|lunes,|15 de diciembre.", "Llegarás a las|5:42 p. m.|Faltan|12|kilómetros.",
"Hace|menos 2 grados.|Nublado.|Hay un 60 por ciento de probabilidad de lluvia.", "Mañana.|Nublado.|Máxima de|5 grados."

To be checked by a native speaker, preferably in the car.
"""

FIXED = """
Perdón, no te entendí.
Perdón, todavía no puedo ayudarte con eso.
¿Qué color quieres?
¿Qué quieres que cambie?
¿Qué asiento?
¿Qué ventana?
¿A dónde quieres ir?
¡Hola! ¿Qué puedo hacer?
De nada.
Prueba con “calienta mi asiento”, “llévame a casa” o “pon las luces en azul”.
No funcionó.
Listo.
¿Qué aplicación?
Esa aplicación no está instalada.
No se abrió.
Todavía no tengo hora de llegada.
Llegaste.
No hay ninguna ruta.
El pronóstico no está disponible ahora.
Para eso se necesita la última versión de ccNC Climate.
Para eso se necesita la última versión de ccNC Ambient Light.
Para eso se necesita la última versión de ccNC Navigation.
Para eso se necesita la última versión de ccNC Setup.
El clima no respondió.
Setup no respondió.
La luz ambiental no respondió.
La navegación no respondió.
El reconocimiento de voz no está disponible.
El micrófono no está disponible.
No te entendí.
Voice necesita el micrófono.
Voice no está disponible.
El control del vehículo está desactivado en ccNC Climate.
No puedo cambiar la temperatura de atrás.
El clima de este auto se ajusta con sus propios botones.
¿Qué temperatura quieres?
No pude leer la temperatura del auto, así que no la cambié.
Subí la temperatura.
Bajé la temperatura.
Subí la temperatura del pasajero.
Bajé la temperatura del pasajero.
Encendí el aire acondicionado.
Apagué el aire acondicionado.
Este auto tiene una sola temperatura para todos.
Activé Sync. El lado del pasajero sigue al tuyo.
Desactivé Sync.
Este auto no tiene Solo conductor.
Puse el clima solo para el conductor.
Desactivé Solo conductor.
Encendí el clima en automático.
Apagué el clima.
No puedo cambiar el desempañador trasero.
Encendí el desempañador delantero.
Apagué el desempañador delantero.
¿A dónde quieres el aire: cara, pies o ambos?
¿A dónde quieres el aire entonces?
Puse el aire a la cara.
Puse el aire a la cara y a los pies.
Puse el aire a los pies.
Puse el aire a los pies y al parabrisas.
Puse el aire al parabrisas.
Subí el ventilador.
Bajé el ventilador.
El ventilador ya está apagado.
Todavía no puedo hacer eso con el clima.
El auto no lo aceptó.
Apagué la ventilación de tu asiento.
Apagué la calefacción de tu asiento.
Este auto no tiene volante con calefacción.
Encendí el volante con calefacción.
Apagué el volante con calefacción.
La luz ambiental no respondió.
El color de la luz ambiental de este auto no se puede cambiar aquí.
El auto no tiene ese color.
La navegación no está disponible.
No hay casa guardada en ccNC Navigation.
No hay trabajo guardado en ccNC Navigation.
La ruta no empezó.
Te llevo a casa.
Te llevo al trabajo.
El mapa no se abrió.
Cancelé la ruta.
Todavía no puedo hacer eso con la navegación.
No encontré ningún cargador cerca.
Te llevo al cargador más cercano.
Detuve el preacondicionamiento de la batería.
El preacondicionamiento de la batería no está activado.
El preacondicionamiento de la batería ya está activado.
El modo de acondicionamiento de la batería está desactivado en Setup.
Primero enciende el auto.
Le pedí al vehículo que active el preacondicionamiento. Puede tardar unos 2 minutos en activarse.
Todavía no puedo hacer eso con Setup.
El auto tiene que estar encendido para mover las ventanas.
Las ventanas de atrás solo se mueven con sus botones.
No puedo controlar las ventanas.
Todas las ventanas están cerradas.
Todas las ventanas están abiertas.
Hay ventanas abiertas.
"""

# the car's colour names (English on the units seen so far), as the Spanish reply says them (lang/es/pairs.txt)
COLOURS = ["blanco polar", "blanco luna", "azul hielo", "azul océano", "verde jade", "verde orquídea", "amarillo fresia",
           "rojo amanecer", "morado aurora", "violeta relámpago", "rojo", "naranja", "amarillo", "verde", "azul", "morado",
           "blanco", "rosa"]

# Windows.nombre()
VENTANAS = ["tu ventana", "la ventana del pasajero", "las ventanas delanteras", "las ventanas de atrás",
            "la ventana trasera izquierda", "la ventana trasera derecha", "todas las ventanas"]

# Act's conditions in Spanish, each once
CONDITIONS = ["Despejado", "Algunas nubes", "Nubes dispersas", "Nublado", "Nublado, despejando más tarde",
              "Despejado, nublado más tarde", "Chubascos", "Lluvia", "Lluvia, despejando más tarde", "Nieve",
              "Nieve, despejando más tarde", "Aguanieve", "Aguanieve, despejando más tarde", "Tormentas", "Neblina"]


def temps():
    # every region's range (TempRange): 59-90 F, 15.5-32 C, as a Spanish reply writes them ("21.5°", Mexico's point)
    out = ["LO", "HI"] + ["%d°" % f for f in range(59, 91)]
    c = 15.5
    while c <= 32.0:
        out.append(("%d°" % c) if c == int(c) else ("%.1f°" % c))
        c += 0.5
    return out


def main():
    lines = [l for l in FIXED.strip().splitlines() if l.strip()]
    for whose in ("", " del pasajero"):
        for t in temps():
            lines.append("Puse la temperatura%s a %s." % (whose, t))
            for d in ("Subí", "Bajé"):
                lines.append("%s la temperatura%s a %s." % (d, whose, t))
    for n in range(1, 9):
        lines.append("Puse el ventilador en %d." % n)
        lines.append("Puse el ventilador en %d y apagué el modo automático." % n)
    for de in ("de tu asiento", "del asiento del pasajero", "de los asientos delanteros", "de los asientos traseros"):
        for que in ("la calefacción", "la ventilación"):
            lines.append("Apagué %s %s." % (que, de))
            for lv in ("bajo", "medio", "alto"):
                lines.append("Puse %s %s en %s." % (que, de, lv))
    for what in ("calefacción", "ventilación"):
        lines.append("Ese asiento no tiene %s." % what)
        lines.append("Estos asientos no tienen %s." % what)
    for lv in ("bajo", "medio"):
        lines.append("Bajé la calefacción de tu asiento al nivel %s." % lv)
    for v in VENTANAS:
        lines.append("Cerrando %s." % v)
        for how in ("", " un poco", " a la mitad"):
            lines.append("Abriendo %s%s." % (v, how))
        lines.append("No pude abrir %s." % v)
        plural = v.startswith("las") or v.startswith("todas")
        lines.append("%s %s." % (v[0].upper() + v[1:], "están abiertas" if plural else "está abierta"))
    for c in COLOURS:
        lines.append("Puse la luz ambiental en %s." % c)
    # the pieces (Act's Spanish time, ETA and weather)
    lines += ["Son las", "Es la", "Hoy es", "Llegarás a las", "Llegarás a la", "Faltan", "Falta", "Estás a", "En",
              "Hace", "Mañana.", "Máxima de", "Mínima de"]
    for h in range(1, 13):
        for m in range(60):
            for ap in ("a. m.", "p. m."):
                lines.append("%d:%02d %s" % (h, m, ap))
    days = [31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
    for i, mes in enumerate(["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre",
                             "octubre", "noviembre", "diciembre"]):
        for d in range(1, days[i] + 1):
            lines.append("%d de %s." % (d, mes))
    lines += [d + "," for d in ("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")]
    # CarPlay's distance left / to the next turn: whole numbers, and tenths below 20
    lines += [str(n) for n in range(1000)]
    lines += ["%d.%d" % (n, t) for n in range(20) for t in range(10)]
    for u in ("kilómetros", "millas", "metros", "yardas", "pies", "kilómetro", "milla", "metro", "yarda", "pie"):
        lines += [u + ".", u + ","]
    for u in ("un kilómetro", "una milla", "un metro", "una yarda", "un pie"):   # a distance of 1, said whole (Act.etaEs)
        lines += [u + ".", u + ","]
    for t in range(-60, 131):
        lines.append(("menos %d" % -t if t < 0 else "%d" % t) + (" grado." if abs(t) == 1 else " grados."))
    for c in CONDITIONS:
        lines.append(c + ".")
    for n in range(40, 101):
        lines.append("Hay un %d por ciento de probabilidad de lluvia." % n)
    seen = set()
    for l in lines:
        if l not in seen:
            seen.add(l)
            print(l)


if __name__ == "__main__":
    main()
