"""
What a driver says in Spanish for each thing ccNC Voice can do (the ccnc.voice.es language pack): the same intents as
phrases.py, templates expanded into training sentences (train.py --lang es) and into the recogniser's phrase list
(grammar.py --lang es). Brain.java pulls the values back out with its Spanish rules.

Words are written the way Vosk's small Spanish model writes them (vosk-model-small-es-0.42): lower case, accents kept
("calefacción", "también"). Both Latin American and Spain wording is here ("carro", "coche", "auto"; "clima", "aire
acondicionado"). Numbers may be digits: they're spelt out for the recogniser.

To be checked by a native speaker, preferably in the car: the wording is a careful first pass, not a fluent one.
"""

TEMPS = ["16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "21,5", "22,5", "68", "70", "72",
         "74", "75", "veinte", "veintiuno", "veintidós", "veintitrés", "diecinueve", "dieciocho", "setenta",
         "setenta y dos", "veintidós y medio"]
COLOURS = ["azul", "rojo", "verde", "morado", "blanco", "amarillo", "naranja", "rosa", "violeta", "azul océano",
           "azul hielo", "blanco polar", "blanco luna", "verde jade", "rojo amanecer", "morado aurora", "violeta relámpago",
           "verde orquídea", "cian", "azul cielo", "púrpura"]
PLACES = ["costco", "el aeropuerto", "walmart", "la calle mayor 123", "la gasolinera más cercana",
          "starbucks", "la casa de mi mamá", "el hospital", "el centro", "la estación de tren", "el centro comercial",
          "ikea", "una cafetería", "el mcdonald's más cercano", "madrid", "ciudad de méxico", "una farmacia", "la playa",
          "la biblioteca", "canadian tire", "un restaurante", "el dentista", "un estacionamiento", "un parking",
          "un lavado de autos", "el supermercado", "un hotel", "el gimnasio", "la escuela", "el banco", "una gasolinera",
          "el museo", "correos", "el ayuntamiento", "la farmacia más cercana", "la avenida reforma 45", "barcelona",
          "la panadería", "el mercado", "el cine", "el estadio"]
# Who or what a request outside ccNC's actions is about ("llama a {f}"): real words here; train.py adds made-up ones.
FILLER = ["juan", "maría", "mi mamá", "la oficina", "una pizza", "la historia", "las noticias", "el fútbol", "papá",
          "el presidente"]
APPS = ["el clima", "la climatización", "la navegación", "el mapa", "los mapas", "los medios", "la música", "la radio",
        "el teléfono", "el tiempo", "la configuración", "los ajustes", "la energía", "las notas de voz", "la nota de voz",
        "mi música"]
# the seat named after "asiento" ("el asiento del pasajero", "el asiento del conductor")
SEATS = ["", "del conductor", "del pasajero", "delantero", "trasero", "de atrás", "izquierdo", "derecho",
         "de mi esposa", "de mi esposo", "mío"]
LEVELS = ["", "bajo", "medio", "alto", "al máximo", "al mínimo", "nivel uno", "nivel dos", "nivel tres", "a tope",
          "en dos", "en tres", "un poco"]

I = {}

I["climate.temp_set"] = [
    "pon la temperatura a {t}", "pon la temperatura a {t} grados", "pon {t} grados", "ponlo a {t}",
    "temperatura {t}", "{t} grados", "cambia la temperatura a {t}", "pon la calefacción a {t}", "quiero {t} grados",
    "pon el lado {s} a {t}", "pon la temperatura del lado {s} a {t}", "puedes poner {t} grados",
    "pon el interior a {t}", "clima {t} grados", "sube la temperatura a {t}", "baja la temperatura a {t}",
    "ajusta la temperatura a {t}", "pon el aire a {t}", "pon el clima a {t}", "pon {t} grados centígrados",
    "pon {t} fahrenheit", "pon el carro a {t} grados", "temperatura a {t}", "establece la temperatura en {t}",
    "ponga la temperatura a {t}", "configura la temperatura a {t}",
]
I["climate.warmer"] = [
    "tengo frío", "hace frío aquí", "me estoy congelando", "más calor", "más calor por favor",
    "un poco más de calor", "sube la calefacción", "aumenta la calefacción", "aumenta la temperatura",
    "sube la temperatura", "calienta", "calienta el carro", "calienta el coche", "calienta un poco",
    "temperatura más alta", "puedes calentar", "hace demasiado frío", "el carro está frío", "más calefacción",
    "tengo un poco de frío", "tengo mucho frío", "me está dando frío", "hace mucho frío aquí", "qué frío hace",
    "tenemos frío", "calienta el interior", "estoy helado", "estoy helada", "hace un frío tremendo", "pon más caliente",
    "más caliente",
]
I["climate.cooler"] = [
    "tengo calor", "hace calor aquí", "tengo demasiado calor", "más fresco", "más fresco por favor", "un poco más fresco",
    "baja la calefacción", "reduce la calefacción", "baja la temperatura", "reduce la temperatura", "refresca",
    "refresca el carro", "enfría el coche", "me estoy asando", "hace un calor", "menos calor", "temperatura más baja",
    "puedes refrescar", "hace demasiado calor", "enfría el carro", "menos calefacción", "hace demasiado calor aquí",
    "estoy sudando", "tengo un poco de calor", "tengo mucho calor", "me está dando calor", "hace mucho calor aquí",
    "qué calor hace", "tenemos calor", "me muero de calor", "refresca el interior", "pon más frío", "más frío",
    "hace un calor tremendo",
]
I["climate.ac"] = [
    "enciende el aire", "enciende el aire acondicionado", "prende el aire", "prende el aire acondicionado",
    "aire acondicionado encendido", "apaga el aire", "apaga el aire acondicionado", "quita el aire", "pon el aire",
    "activa el aire acondicionado", "desactiva el aire acondicionado", "para el aire acondicionado", "a c encendido",
    "enciende el a c", "apaga el a c", "puedes encender el aire", "necesito el aire acondicionado",
    "aire acondicionado", "conecta el aire", "desconecta el aire acondicionado",
]
I["climate.sync"] = [
    "activa la sincronización", "sincronización", "sincroniza el clima", "sincroniza la temperatura",
    "sincroniza las temperaturas", "desactiva la sincronización", "quita la sincronización",
    "quita la sincronización de la temperatura", "pon al pasajero a mi temperatura", "la misma temperatura para todos",
    "sincroniza el lado del pasajero", "sincronización activada", "sincronización desactivada", "sync",
    "la misma temperatura en los dos lados", "pon la misma temperatura en ambos lados", "activa sync", "desactiva sync",
]
I["climate.driver_only"] = [
    "clima solo conductor", "solo conductor", "activa solo conductor", "desactiva solo conductor",
    "el clima solo para el conductor", "solo el conductor", "solo el lado del conductor", "el aire solo para el conductor",
    "cambia a solo conductor", "modo solo conductor", "clima solo para mí", "solo mi lado", "únicamente el conductor",
    "climatización solo del lado del conductor", "nada más el conductor",
]
I["climate.power"] = [
    "apaga el clima", "apaga la calefacción", "quita la calefacción", "para la calefacción", "enciende la calefacción",
    "prende la calefacción", "calefacción encendida", "calefacción apagada", "apaga la climatización",
    "enciende la climatización", "apágalo todo", "apaga todo el clima", "enciende el clima", "prende el clima",
    "pon la calefacción", "apaga la ventilación y la calefacción", "apaga el control de clima",
    "enciende el control de clima",
]
I["climate.defrost"] = [
    "deshielo", "quita el vaho del parabrisas", "activa el deshielo", "deshielo delantero", "descongelar el parabrisas",
    "el parabrisas está empañado", "limpia el parabrisas de vaho", "no veo nada por el parabrisas",
    "apaga el deshielo", "quita el deshielo", "deshielo trasero", "enciende el deshielo trasero",
    "los vidrios están empañados", "los cristales están empañados", "el parabrisas tiene vaho", "hay vaho",
    "quita el vaho", "se empañan las ventanas", "hay vaho en el parabrisas", "descongelar", "niebla en el parabrisas",
    "quita el deshielo", "está todo empañado", "el parabrisas está muy empañado", "quita el vaho de los vidrios", "pon el deshielo",
]
I["climate.mode"] = [
    "el aire a los pies", "echa el aire a mis pies", "ventilación a los pies", "el aire a la cara", "el aire en mi cara",
    "rejillas hacia la cara", "el aire a la cara y a los pies", "cara y pies", "dirige el aire a los pies",
    "el aire hacia el piso", "dirige el aire a mi cara", "dirección del aire pies", "dirección del aire cara",
    "cambia la dirección del aire", "sopla a mis pies", "pon el aire abajo", "el aire al piso y al parabrisas",
    "pies y parabrisas", "el aire arriba y abajo", "el aire a la cara por favor", "manda el aire a mis pies",
    "calienta mis pies", "sopla a mi cara", "pon el aire a los pies", "modo cara", "modo pies", "el aire hacia arriba",
    "el aire hacia abajo",
]
I["climate.fan_up"] = [
    "más ventilación", "sube la ventilación", "aumenta la ventilación", "aumenta el ventilador", "ventilador más fuerte",
    "sopla más fuerte", "más aire", "sube el ventilador", "ventilación más fuerte", "ventilación al máximo",
    "ventilador al máximo", "necesito más aire", "acelera el ventilador", "ventilador más alto",
]
_ES_N = ["uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho"]
# a fan level said outright ("pon el ventilador en cinco"): the climate app sets that level, up or down
I["climate.fan_up"] += [p.format(n) for n in _ES_N
                        for p in ["pon el ventilador en {}", "ventilador {}", "ventilador a {}", "ventilación nivel {}",
                                  "pon la ventilación en {}", "ajusta la velocidad del ventilador a {}"]]
I["climate.fan_down"] = [
    "menos ventilación", "baja la ventilación", "reduce la ventilación", "baja el ventilador", "ventilador más suave",
    "demasiado aire", "menos aire", "frena el ventilador", "ventilación más suave", "ventilación al mínimo",
    "el ventilador hace mucho ruido", "ventilador más bajo", "ventilación más baja", "reduce el ventilador",
]
I["climate.fan_down"] += [p.format(n) for n in ["uno", "dos", "tres", "cuatro"]
                          for p in ["baja la ventilación a {}", "baja el ventilador a {}"]]
I["seat.heat"] = [
    "calienta mi asiento", "enciende el asiento con calefacción", "asiento con calefacción", "calienta el asiento",
    "asiento con calefacción {l}", "enciende la calefacción del asiento {s}", "calefacción del asiento {s} {l}",
    "enciende el asiento con calefacción {s}", "tengo el trasero frío", "apaga el asiento con calefacción",
    "apaga la calefacción del asiento {s}", "deja de calentar mi asiento", "calienta el asiento {s}",
    "calefacción del asiento {l}", "pon el asiento con calefacción {l}", "enciende los asientos con calefacción",
    "apaga los asientos con calefacción", "mi asiento está frío", "sube la calefacción del asiento",
    "baja la calefacción del asiento", "asiento con calefacción {s} {l}", "calienta los asientos", "quita el asiento con calefacción",
    "prende el asiento caliente",
]
I["seat.vent"] = [
    "ventila mi asiento", "enciende la ventilación del asiento", "asiento ventilado", "refresca mi asiento",
    "asiento ventilado {l}", "enciende la ventilación del asiento {s}", "ventilación del asiento {s} {l}",
    "enciende el asiento ventilado {s}", "tengo la espalda sudada", "apaga la ventilación del asiento",
    "apaga el asiento ventilado {s}", "deja de ventilar mi asiento", "ventila el asiento {s}", "ventilación del asiento {l}",
    "pon el asiento ventilado {l}", "enciende los asientos ventilados", "apaga los asientos ventilados",
    "mi asiento está caliente", "refresca el asiento {s}", "ventila los asientos", "enfría mi asiento",
]
I["wheel.heat"] = [
    "calienta el volante", "enciende el volante con calefacción", "volante con calefacción", "volante caliente",
    "volante con calefacción encendido", "apaga el volante con calefacción", "volante con calefacción apagado", "tengo las manos frías",
    "calefacción del volante", "enciende la calefacción del volante", "apaga la calefacción del volante",
    "el volante está frío", "quita el volante con calefacción",
]
I["ambient.color"] = [
    "pon la luz ambiental en {c}", "cambia la luz ambiental a {c}", "luz ambiental {c}", "pon las luces en {c}",
    "iluminación ambiental {c}", "cambia las luces interiores a {c}", "ambiente {c}", "pon el ambiente en {c}",
    "puedes poner las luces en {c}", "cambia el color de las luces a {c}", "quiero las luces {c}", "luces {c}",
    "iluminación {c}", "pon la iluminación interior en {c}", "color ambiental {c}", "cambia la iluminación a {c}",
]
I["nav.home"] = [
    "llévame a casa", "vamos a casa", "volvamos a casa", "regresa a casa", "a casa", "navega a casa", "ruta a casa",
    "cómo llego a casa", "conduce a casa", "guíame a casa", "quiero ir a casa", "de vuelta a casa", "rumbo a casa",
    "llévame a mi casa", "ir a casa", "a casa por favor", "navegación a casa",
]
I["nav.work"] = [
    "llévame al trabajo", "navega al trabajo", "vamos al trabajo", "ruta al trabajo", "llévame a la oficina",
    "vamos a la oficina", "rumbo a la oficina", "rumbo al trabajo", "al trabajo", "a la oficina", "voy al trabajo",
    "cómo llego al trabajo", "cómo llego a la oficina", "navegación al trabajo", "ir al trabajo",
]
I["nav.place"] = [
    "llévame a {p}", "conduce a {p}", "ruta a {p}", "vamos a {p}", "navega a {p}", "busca {p}", "cómo llego a {p}",
    "encuentra {p}", "dónde está {p}", "búscame {p}", "quiero ir a {p}", "muéstrame {p}", "busca {p} cerca de aquí",
    "hay {p} cerca", "encuentra {p} cerca de mí", "guíame a {p}", "navegación a {p}", "rumbo a {p}",
    "me gustaría ir a {p}", "dirígete a {p}", "dónde queda {p}", "indicaciones para {p}", "ir a {p}",
]
I["nav.place"] += ["busca una pizzería", "busca un café", "busca un lugar de hamburguesas", "busca un restaurante de sushi"]
I["nav.charger"] = [
    "busca un cargador", "busca una estación de carga", "dónde está el cargador más cercano", "necesito cargar",
    "llévame a un cargador", "estación de carga más cercana", "busca un cargador rápido", "búscame un lugar para cargar",
    "navega al cargador más cercano", "batería baja busca un cargador", "cargadores cerca de aquí", "dónde puedo cargar",
    "encuentra un punto de carga", "busca una carga rápida", "ruta a una estación de carga",
    "muestra los cargadores cercanos", "dónde cargo el carro", "el cargador más cercano por favor",
]
I["nav.cancel"] = [
    "cancela la ruta", "detén la navegación", "cancela la navegación", "termina la ruta", "para la navegación",
    "cancela la guía", "sal de la navegación", "ya no necesito la ruta", "borra el destino", "cancela el destino",
    "deja de guiarme", "fin de la navegación", "quita la ruta",
]
I["query.eta"] = [
    "cuándo llegamos", "a qué hora llegamos", "cuál es mi hora de llegada", "cuánto falta para llegar", "falta mucho",
    "a qué distancia está", "llegamos pronto", "cuántos kilómetros faltan", "tiempo hasta el destino",
    "distancia hasta el destino", "cuánto tiempo falta", "cuál es la próxima indicación", "dónde tengo que girar",
    "cuál es la siguiente vuelta", "está muy lejos", "hora de llegada", "cuánto queda", "cuándo llego",
    "dónde giro", "cuánto nos falta",
]
I["query.weather"] = [
    "qué tiempo hace", "cómo está el clima afuera", "cuál es el pronóstico", "va a llover", "qué temperatura hace afuera",
    "hace frío afuera", "hace calor afuera", "el tiempo hoy", "el tiempo mañana", "cuál es el pronóstico del tiempo",
    "va a nevar", "necesito paraguas", "cómo está afuera", "pronóstico del tiempo", "qué tiempo hará mañana",
    "el tiempo esta noche", "dime el tiempo", "cuál es la temperatura afuera", "el tiempo por favor", "hace buen tiempo",
    "qué tiempo va a hacer mañana", "cómo va a estar el día",
]
I["query.time"] = [
    "qué hora es", "dime la hora", "qué fecha es", "qué día es hoy", "cuál es la fecha de hoy",
    "la hora por favor", "tienes la hora", "qué día es", "en qué fecha estamos", "me dices la hora",
]
I["media.play"] = [
    "pon música", "reproducir", "reanuda", "reanuda la música", "pon la música", "continúa la reproducción",
    "vuelve a poner la música", "reproduce la canción", "continúa", "empieza a reproducir", "música", "dale play",
    "reproduce música",
]
I["media.pause"] = [
    "pausa", "ponlo en pausa", "para la música", "detén la música", "detén la reproducción", "cállate", "quita la música",
    "pausa la música", "pon la música en pausa", "silencio", "apaga la música", "para la canción", "stop la música",
]
I["media.next"] = [
    "siguiente canción", "salta", "salta esta canción", "siguiente pista", "pon la siguiente canción", "siguiente",
    "cambia de canción", "no me gusta esta canción", "pasa a la siguiente", "otra canción", "pasa a la siguiente pista",
    "la que sigue",
]
I["media.previous"] = [
    "canción anterior", "vuelve atrás", "la canción de antes", "pista anterior", "pon la última canción otra vez",
    "repite eso", "empieza la canción de nuevo", "vuelve a la pista anterior", "anterior", "la anterior",
]
I["app.open"] = [
    "abre {a}", "muestra {a}", "ve a {a}", "inicia {a}", "abre la aplicación {a}", "muéstrame {a}", "cambia a {a}",
    "entra en {a}", "lanza {a}", "quiero {a}", "abra {a}", "ábreme {a}",
]
I["ev.condition_on"] = [
    "inicia el pre acondicionamiento de la batería", "activa el pre acondicionamiento de la batería",
    "pre acondicionar la batería", "calienta la batería", "inicia el pre acondicionamiento", "activa el pre acondicionamiento",
    "prepara la batería para cargar", "inicia el acondicionamiento de la batería",
    "activa el acondicionamiento de la batería",
    "pre acondicionamiento de la batería", "pre acondicionamiento", "empieza el pre acondicionamiento",
    "prepara la batería para la carga rápida", "puedes pre acondicionar la batería", "calienta la batería para cargar",
    "acondicionamiento de la batería", "enciende la calefacción de la batería", "empieza a calentar la batería",
]
I["ev.condition_off"] = [
    "detén el pre acondicionamiento", "detén el pre acondicionamiento de la batería",
    "desactiva el pre acondicionamiento de la batería", "desactiva el pre acondicionamiento", "cancela el pre acondicionamiento",
    "cancela el pre acondicionamiento de la batería", "pre acondicionamiento desactivado", "deja de calentar la batería",
    "para de calentar la batería", "detén el acondicionamiento de la batería",
    "desactiva el acondicionamiento de la batería", "apaga la calefacción de la batería",
    "quita el pre acondicionamiento", "para el pre acondicionamiento",
]
I["chat.hello"] = ["hola", "buenos días", "buenas tardes", "buenas noches", "buenas", "qué tal", "hola qué tal", "oye",
                   "hola de nuevo"]
I["chat.thanks"] = ["gracias", "muchas gracias", "mil gracias", "genial gracias", "perfecto gracias", "estupendo gracias",
                    "bien hecho", "muy bien", "perfecto", "gracias de verdad", "vale gracias", "muy amable", "gracias",
                    "gracias", "gracias", "muchas gracias"]
I["chat.help"] = ["qué sabes hacer", "ayuda", "qué puedo decir", "cómo funciona", "qué puedes hacer", "qué haces",
                  "dame ejemplos", "qué comandos hay", "cómo te uso", "ayúdame"]
I["chat.cancel"] = ["déjalo", "cancela", "olvídalo", "nada", "para", "no", "cierra", "vete", "eso es todo", "ya está",
                    "sal", "no gracias", "está bien así", "nada de nada"]
# Things nobody asked ccNC to do: the model learns a place for them, so they don't land on the nearest action.
I["other"] = [
    "cuéntame un chiste", "quién ganó el partido anoche", "cuál es el sentido de la vida", "qué altura tiene la torre eiffel",
    "manda un mensaje a juan", "llama a mi mamá", "lee mis mensajes", "cuál es la capital de francia", "pide una pizza",
    "reserva una mesa para dos", "cuánto vale la acción de apple", "traduce hola al inglés", "pon una alarma a las siete",
    "recuérdame comprar leche", "cuántos años tiene el presidente", "cuéntame una historia", "qué tengo en mi agenda",
    "quién eres", "estás vivo", "cierra las puertas con seguro", "abre la cajuela", "abre el maletero", "abre el techo solar",
    "toca el claxon", "enciende las luces", "cuál es la presión de las llantas", "cuál es mi autonomía",
    "cuánto es quince por siete", "eh", "este", "mmm", "sí", "qué", "cómo", "creo que", "quizás más tarde",
    # near misses: other controls, volume, the screen, negations
    "sube el volumen", "aumenta el volumen", "baja el volumen", "reduce el volumen", "baja la radio", "sube la radio",
    "más alto", "más bajo por favor", "silencia el sonido", "apaga la pantalla", "pantalla apagada", "apaga el display",
    "sube el brillo", "baja el brillo de la pantalla", "no tengo frío", "no tengo calor", "no hace frío",
    "no hace tanto calor", "no enciendas la calefacción", "deja la temperatura", "la temperatura está bien", "estoy bien",
    "deja la calefacción", "apaga las luces", "enciende los limpiaparabrisas", "apaga el motor", "arranca el carro",
    "a qué velocidad voy", "cuál es el límite de velocidad", "cuánta batería queda", "enciende las luces altas",
    # requests about someone or something ccNC can't act on: {f} is a name or topic
    "llama a {f}", "escribe a {f}", "manda un mensaje a {f}", "quién es {f}", "cómo se escribe {f}", "qué significa {f}",
    "recuérdame llamar a {f}", "manda un correo a {f}", "pon un podcast sobre {f}", "busca un podcast de {f}",
    # lost things aren't places to search for
    "busca mi teléfono", "dónde está mi carro", "dónde están mis llaves", "dónde dejé el carro", "encuentra mis llaves",
    "dónde está mi cartera",
    "cierra el techo solar", "abre la cortina", "cierra la cortina",
]

# windows (the body control module's window command; ccNC Voice Windows.java)
I["window.open"] = [
    "abre mi ventana", "abre la ventana", "baja mi ventana", "baja la ventana", "baja el vidrio", "baja la ventanilla",
    "abre un poco la ventana", "abre mi ventana un poco", "abre mi ventana a la mitad", "abre la ventana del pasajero",
    "baja la ventana del pasajero", "abre las ventanas de atrás", "abre todas las ventanas", "baja todas las ventanas",
    "baja las ventanas", "abre las ventanas", "abre las ventanillas", "ventanas abiertas", "abre las ventanas delanteras",
    "abre la ventana trasera izquierda", "abre la ventana trasera derecha", "baja las ventanas a la mitad",
    "abre un poco la ventana del pasajero", "deja entrar aire fresco", "abre un poco las ventanas",
    "abre la ventana del conductor", "abre la ventana detrás de mí", "baja el vidrio del conductor",
    "baja la ventana delantera", "baja un poco la ventana", "abre un poco los vidrios",
]
I["window.close"] = [
    "cierra mi ventana", "cierra la ventana", "sube mi ventana", "sube la ventana", "sube el vidrio",
    "cierra la ventana del pasajero", "cierra las ventanas de atrás", "cierra todas las ventanas", "sube todas las ventanas",
    "sube las ventanas", "cierra las ventanillas", "cierra las ventanas", "ventanas cerradas", "cierra las ventanas delanteras",
    "cierra la ventana trasera izquierda", "cierra la ventana del conductor", "sube el vidrio del conductor",
    "sube la ventanilla", "cierra la ventana trasera derecha",
]
I["query.windows"] = [
    "están cerradas mis ventanas", "están abiertas las ventanas", "hay alguna ventana abierta",
    "dejé una ventana abierta", "las ventanas están cerradas", "hay una ventana abierta", "qué ventanas están abiertas",
    "revisa las ventanas", "está abierta mi ventana", "los vidrios están cerrados", "están abiertos los vidrios",
    "está abierta la ventana del pasajero", "hay ventanas abiertas",
]

# wording added after the first training run (variants of what the held-out set showed it missing)
I["climate.warmer"] += ["haz que haga más calor", "que suba la temperatura", "haz que suba la calefacción",
                        "quiero más calor"]
I["climate.cooler"] += ["haz que haga más fresco", "que baje la temperatura", "estoy sudando mucho",
                        "quiero menos calor"]
I["climate.fan_down"] += ["sopla menos", "que sople menos", "ventilador menos fuerte", "menos fuerte el ventilador"]
I["app.open"] += ["pon la radio", "pon el mapa", "pon la navegación"]
I["ev.condition_off"] += ["deja de acondicionar la batería", "deja de calentar la batería ya",
                          "deja el pre acondicionamiento", "ya no calientes la batería"]
I["chat.help"] += ["cómo se usa esto", "cómo funcionas", "para qué sirves"]
I["other"] += ["abre el capó", "abre el cofre del carro", "cierra el capó", "abre la puerta", "abre la guantera"]
I["climate.cooler"] += ["ponlo más frío", "un poco más frío", "más frío por favor", "la quiero más fría", "más fresquito"]
# review round: Latin American driving words, "clima" as the weather, enclitic verbs
I["nav.place"] += ["maneja a {p}", "maneja hasta {p}", "maneja hacia {p}"]
I["nav.home"] += ["maneja a casa", "volvemos a casa", "regresamos a casa"]
I["nav.work"] += ["maneja al trabajo", "maneja a la oficina"]
I["query.weather"] += ["qué clima hace", "cómo está el clima", "cómo está el clima hoy", "el clima de mañana",
                       "cómo estará el clima mañana", "qué clima va a hacer", "dime el clima", "el clima de hoy"]
I["climate.fan_down"] += ["bájale al ventilador", "bájale a la ventilación"]
I["climate.cooler"] += ["bájale a la calefacción", "bájale a la temperatura"]
I["climate.power"] += ["apágalo todo por favor", "para la calefacción", "para el clima"]
I["climate.ac"] += ["para el aire acondicionado", "quítale el aire", "ponle el aire acondicionado"]
I["ambient.color"] += ["pon las luces {c}", "luces de color {c}"]

# ---- 1.0.1: más formas de decirlo ----
I["seat.heat"] += [
    "enciende los asientos delanteros con calefacción", "calienta los asientos delanteros",
    "pon los asientos delanteros con calefacción {l}", "pon la calefacción de los asientos en {l}",
    "sube la calefacción de mi asiento", "baja la calefacción de mi asiento", "calienta los dos asientos",
    "enciende la calefacción de los asientos", "apaga la calefacción de los asientos",
]
I["seat.vent"] += [
    "enciende la ventilación de los asientos delanteros", "ventila los asientos delanteros",
    "pon la ventilación de los asientos en {l}", "sube la ventilación de mi asiento", "baja la ventilación de mi asiento",
    "ventila los dos asientos",
]

# ---- 1.0.1: seguimientos (FollowUp.java): una frase que depende del comando anterior ----
I["follow"] = [
    "más", "un poco más", "más alto", "sube un poco más", "sube un poco", "sube más", "aumenta",
    "aumenta más", "todavía más", "menos", "un poco menos", "más bajo", "bájale", "bájale más", "bájalo",
    "bájale un poco", "baja más", "disminuye", "todavía menos", "es demasiado", "demasiado fuerte", "apágalo", "apágala",
    "apaga eso", "vuelve a prenderlo",
    "alto", "en alto", "al máximo", "medio", "en medio", "bajo", "en bajo", "al mínimo", "nivel {n}",
    "ponlo en {n}", "ponlo al máximo", "y el pasajero", "el pasajero también", "para el pasajero",
    "lo mismo para el pasajero", "también el pasajero", "y yo", "yo también", "lo mismo para mí", "y el conductor",
    "el otro", "el otro también", "el otro lado", "el otro asiento", "la otra", "la otra ventana", "los dos",
    "ambos", "para los dos", "solo el pasajero", "nada más el pasajero", "solo yo", "ciérrala",
    "vuelve a cerrarla", "ábrela", "ábrelo", "vuelve a abrirla", "bájala a la mitad",
    "a la mitad", "hasta la mitad", "un poquito", "nada más un poco", "toda", "completamente",
    "ábrela completamente", "ábrela un poco más",
]

I["climate.temp_set"] += ["sube el lado {s} a {t}", "baja el lado {s} a {t}", "pon la calefacción en {t}",
                          "deja la calefacción en {t}", "quiero el aire en {t}", "sube la calefacción a {t}"]
I["nav.charger"] += ["dónde cargo la batería", "dónde puedo cargar el carro", "necesito cargar la batería"]
I["media.pause"] += ["stop", "stop la música"]
