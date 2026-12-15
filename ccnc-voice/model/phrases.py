"""
What a driver says for each thing ccNC Voice can do: templates expanded into training sentences for the intent model
(train.py). Slots in braces are filled from the lists below; the Java side (Brain.java) pulls the values back out with
its own rules, so the model only has to learn which action a sentence asks for.

Keep sentences the way speech recognition writes them: lower case, no punctuation needed, numbers as digits or words.
"""

TEMPS = ["16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "21.5", "22.5", "68", "70", "72",
         "74", "75", "twenty", "twenty one", "twenty two", "twenty three", "nineteen", "eighteen", "seventy", "seventy two"]
COLOURS = ["blue", "red", "green", "purple", "white", "yellow", "orange", "pink", "violet", "ocean blue", "ice blue",
           "polar white", "moon white", "jade green", "sunrise red", "aurora purple", "lightning violet", "freesia yellow",
           "orchid green", "cyan", "sky blue"]
PLACES = ["costco", "the airport", "tim hortons", "walmart", "123 main street", "the nearest gas station", "starbucks",
          "my mom's house", "the hospital", "downtown", "union station", "the mall", "ikea", "a coffee shop",
          "the closest mcdonalds", "45 king street west", "toronto", "the office depot", "a pharmacy", "the beach",
          "home depot", "home hardware", "the library", "canadian tire", "a restaurant", "the dentist", "a parking lot",
          "the train station", "niagara falls", "a car wash", "the grocery store", "the cn tower", "pearson airport",
          "500 queen street", "the rogers centre", "a hotel", "the gym", "school", "the bank", "a gas station"]
# Who or what a request outside ccNC's actions is about ("call {f}"): real words here; train.py adds made-up ones so the
# model learns that an unknown name doesn't decide the action.
FILLER = ["john", "sarah", "my mom", "the office", "pizza", "history", "the news", "football", "dad", "the president"]
APPS = ["climate", "navigation", "the map", "maps", "media", "music", "radio", "phone", "weather", "settings", "ev", "energy",
        "voice memo", "voice memos", "the radio", "my music"]
SEATS = ["", "driver", "my", "passenger", "the passenger", "driver's", "both", "front", "rear", "back", "my wife's", "left", "right"]
LEVELS = ["", "low", "medium", "high", "max", "level 1", "level 2", "level 3", "to 2", "on 3", "all the way", "a little"]

I = {}

I["climate.temp_set"] = [
    "set the temperature to {t}", "set temperature to {t} degrees", "make it {t}", "make it {t} degrees",
    "temperature {t}", "{t} degrees", "change the temp to {t}", "put the heat at {t}", "i want it at {t}",
    "set the {s} side to {t}", "set {s} temperature to {t}", "can you set it to {t} degrees please",
    "set the cabin to {t}", "climate {t} degrees", "turn the temperature to {t}", "adjust temperature to {t}",
    "set the a c to {t}", "set the heat to {t}", "change the temperature to {t} degrees celsius",
    "set it to {t} fahrenheit", "go to {t} degrees", "make the car {t} degrees", "set temp to {t}", "set the temp to {t}",
    "temp {t}", "set the temperature at {t}",
]
I["climate.warmer"] = [
    "i'm cold", "im cold", "it's cold in here", "i'm freezing", "make it warmer", "warmer please", "a bit warmer",
    "turn up the heat", "turn the heat up", "raise the temperature", "increase the temperature", "warm it up",
    "it's chilly", "heat it up a bit", "a little warmer", "bump the temp up", "temperature up", "turn up the temperature",
    "can you make it warmer", "it is too cold", "warm up the car", "more heat", "up the temperature by 2",
    "the car is cold", "i'm a bit chilly", "i'm really cold", "i'm getting cold", "it's really cold in here",
    "it's so cold", "it's very cold", "too cold in here", "make the cabin warmer", "temp up",
]
I["climate.cooler"] = [
    "i'm hot", "im hot", "it's hot in here", "i'm too warm", "make it cooler", "cooler please", "a bit cooler",
    "turn down the heat", "turn the heat down", "lower the temperature", "decrease the temperature", "cool it down",
    "it's stuffy", "it's boiling", "a little cooler", "bump the temp down", "temperature down", "turn down the temperature",
    "can you make it cooler", "it is too hot", "cool down the car", "less heat", "it's too warm in here", "i'm sweating",
    "i'm warm", "i'm really hot", "i'm getting warm", "it's warm in here", "it's really stuffy in here",
    "it's really hot in here", "it's so hot", "it's very warm", "make the cabin cooler", "temp down", "i'm burning up",
]
I["climate.ac"] = [
    "turn on the a c", "turn on the ac", "ac on", "air conditioning on", "turn off the ac", "ac off", "turn off the air conditioning",
    "start the air conditioner", "stop the air conditioning", "switch on the a c", "switch off the a c", "enable ac",
    "disable the air conditioning", "turn the ac on", "turn the ac off", "put the ac on", "air con on", "air con off",
    "can you turn on the air conditioning", "cooling on", "i need the ac",
]
I["climate.power"] = [
    "turn off the climate", "climate off", "turn off the heat", "turn the heater off", "stop the heater", "turn on the climate",
    "climate on", "turn on the heater", "switch the climate off", "shut off the fan and heat", "turn off the hvac",
    "turn on the hvac", "start the heater", "heater on", "heater off", "turn the climate control off", "turn everything off",
]
I["climate.defrost"] = [
    "defrost", "defrost the windshield", "turn on the defroster", "front defrost on", "defog the windshield", "the windshield is foggy",
    "clear the windshield", "i can't see out the windshield", "turn off defrost", "defrost off", "turn on the rear defroster",
    "rear defrost", "defog", "the windows are fogging up", "demist the windscreen", "windshield defrost",
    "turn off the defroster", "stop defrosting", "it's fogging up in here", "the windows are foggy", "it's foggy in here",
    "the windshield is fogged up", "the windows are steaming up", "i can't see anything it's foggy", "clear the fog",
    "the glass is fogging up", "windows are misty",
]
I["climate.mode"] = [
    "air to my feet", "blow air on my feet", "fan to feet", "set the air to face", "air on my face", "vents to face",
    "air to face and feet", "face and feet", "change the air direction to feet", "air flow to the floor",
    "point the air at my face", "fan direction feet", "fan direction face", "change the fan direction",
    "blow the air on my feet", "put the air on the floor", "air to the floor and windshield", "feet and windshield",
    "set the vents to bi level", "air to my face please", "send the air to my feet", "warm my feet", "blow on my face",
    "switch the air to the floor", "air mode face", "air mode feet", "air flow to face", "set airflow to feet",
]
I["climate.fan_up"] = [
    "fan up", "turn up the fan", "more air", "increase the fan speed", "fan speed up", "blow harder", "more fan",
    "raise the fan", "fan higher", "turn the fan up", "fan to max", "max fan", "i need more air flow", "speed up the fan",
]
# a fan level said outright ("set the fan to five"): the climate app sets that level, up or down
I["climate.fan_up"] += [p.format(n) for n in ["one", "two", "three", "four", "five", "six", "seven", "eight"]
                        for p in ["set the fan to {}", "fan speed {}", "fan to {}", "fan level {}", "put the fan on {}", "set fan speed to {}"]]
I["climate.fan_down"] = [
    "fan down", "turn down the fan", "less air", "decrease the fan speed", "fan speed down", "too much air", "less fan",
    "lower the fan", "fan lower", "turn the fan down", "fan to low", "the fan is too loud", "slow down the fan", "quieter fan",
]
I["seat.heat"] = [
    "heat my seat", "turn on the seat heater", "seat heat on", "warm my seat", "heated seat {l}", "turn on {s} seat heat",
    "{s} seat heater {l}", "turn on the {s} heated seat", "my butt is cold", "seat warmer on", "turn off the seat heater",
    "seat heat off", "turn off {s} seat heat", "stop heating my seat", "heat the {s} seat", "seat heating {l}",
    "set the seat heater to {l}", "turn the heated seats on", "heated seats off", "warm up the {s} seat", "my seat is cold",
    "turn up the seat heat", "turn down the seat heat", "seat heat {l}", "heat the seats",
]
I["seat.vent"] = [
    "cool my seat", "turn on the seat ventilation", "seat vent on", "ventilate my seat", "ventilated seat {l}",
    "turn on {s} seat cooling", "{s} seat cooling {l}", "turn on the {s} cooled seat", "my back is sweaty", "seat cooler on",
    "turn off the seat ventilation", "seat cooling off", "turn off {s} seat vent", "stop cooling my seat", "cool the {s} seat",
    "seat ventilation {l}", "set the seat fan to {l}", "turn the cooled seats on", "ventilated seats off", "my seat is hot",
    "air out my seat", "seat fans on", "cool the seats",
]
I["wheel.heat"] = [
    "heat the steering wheel", "turn on the heated steering wheel", "steering wheel heat on", "warm the wheel",
    "heated wheel on", "turn off the steering wheel heater", "wheel heat off", "my hands are cold", "steering wheel warmer",
    "turn the wheel heater on", "heated steering wheel off", "warm up the steering wheel", "the wheel is cold",
]
I["ambient.color"] = [
    "change the ambient light to {c}", "set the ambient lighting to {c}", "ambient light {c}", "make the lights {c}",
    "turn the mood lighting {c}", "change the interior lights to {c}", "{c} ambient light", "set the mood light to {c}",
    "can you make the ambient lights {c}", "switch the ambient colour to {c}", "change the color of the lights to {c}",
    "i want {c} lights", "make it {c}", "set the cabin lights to {c}", "ambient colour {c}", "change the lighting to {c}",
]
I["nav.home"] = [
    "take me home", "navigate home", "go home", "directions home", "drive home", "let's go home", "home please",
    "route to home", "how do i get home", "navigate to my house", "take me to my house", "start navigation home",
    "get me home", "find the way home", "head home",
]
I["nav.work"] = [
    "take me to work", "navigate to work", "go to work", "directions to work", "drive to the office", "route to work",
    "navigate to the office", "take me to the office", "get me to work", "head to work", "start navigation to work",
]
I["nav.place"] = [
    "navigate to {p}", "take me to {p}", "directions to {p}", "go to {p}", "drive to {p}", "find {p}",
    "how do i get to {p}", "route to {p}", "let's go to {p}", "search for {p}", "where is {p}", "find me {p}",
    "start navigation to {p}", "get directions to {p}", "bring me to {p}", "i want to go to {p}", "show me {p}",
    "look for {p} nearby", "is there {p} near me", "find a {p} near me",
]
I["nav.charger"] = [
    "find a charger", "find a charging station", "where's the nearest charger", "i need to charge", "take me to a charger",
    "nearest charging station", "find a fast charger", "find me somewhere to charge", "navigate to the closest charger",
    "i'm low on battery find a charger", "charging stations near me", "where can i charge", "find an ev charger",
    "find a supercharger", "route to a charging station", "show chargers nearby", "find a dc fast charger",
]
I["nav.cancel"] = [
    "cancel the route", "stop navigation", "cancel navigation", "end the route", "stop the route", "end navigation",
    "stop guidance", "cancel guidance", "quit navigation", "i don't need directions anymore", "clear the destination",
    "cancel directions", "stop giving me directions",
]
I["query.eta"] = [
    "when will i get there", "when do we arrive", "what's my eta", "how long until we get there", "how much longer",
    "how far is it", "how far away is it", "what time will we arrive", "are we there yet", "how many kilometers left",
    "time to destination", "distance to destination", "what's my arrival time", "how long is the drive",
    "when do i get home", "how long left", "what's the next turn", "where do i turn next", "what is the next turn",
    "what is my eta",
]
I["query.weather"] = [
    "what's the weather", "how's the weather", "what's the weather like", "is it going to rain", "what's the temperature outside",
    "how cold is it outside", "how hot is it outside", "weather today", "weather tomorrow", "what's the forecast",
    "will it snow", "do i need an umbrella", "what's it like outside", "is it cold out", "weather forecast",
    "what's the weather tonight", "what will the weather be tomorrow", "how warm is it outside",
    "what is the weather", "what is the forecast", "what is the temperature outside", "what's the temperature", "tell me the weather",
    "tell me about the weather",
]
I["query.time"] = [
    "what time is it", "what's the time", "tell me the time", "what's the date",
    "what is the date", "what is the time", "what day is it", "what's today's date",
    "current time", "time please", "do you know what time it is",
]
I["media.play"] = [
    "play music", "play", "resume", "resume the music", "start the music", "play some music", "continue playing",
    "unpause", "play the song", "keep playing", "start playing", "music on", "put some music on",
]
I["media.pause"] = [
    "pause", "pause the music", "stop the music", "stop playing", "be quiet", "mute the music", "pause it", "hold the music",
    "stop the song", "silence", "turn the music off", "music off", "shush",
]
I["media.next"] = [
    "next song", "skip", "skip this song", "next track", "play the next song", "skip this", "next", "change the song",
    "i don't like this song", "skip ahead", "go to the next track", "another song",
]
I["media.previous"] = [
    "previous song", "go back", "last song", "previous track", "play the last song again", "back one song",
    "play that again", "replay the song", "go to the previous track", "restart the song",
]
I["app.open"] = [
    "open {a}", "show {a}", "go to {a}", "launch {a}", "open the {a} app", "show me {a}", "switch to {a}", "bring up {a}",
    "start {a}", "take me to {a}", "i want {a}", "open up {a}",
]
I["chat.hello"] = ["hello", "hi", "hey", "hey there", "good morning", "good evening", "hi there", "yo", "hello there"]
I["chat.thanks"] = ["thanks", "thank you", "thanks a lot", "cheers", "great thanks", "perfect thank you", "awesome thanks",
                    "nice", "good job", "that's great",
                    "thanks so much", "thank you so much", "ok thanks", "thanks very much", "thank you very much"]
I["chat.help"] = ["what can you do", "help", "what can i say", "how do i use this", "what are you able to do", "what do you do",
                  "give me some examples", "what commands are there", "how does this work"]
I["chat.cancel"] = ["never mind", "nevermind", "cancel", "forget it", "nothing", "stop", "no", "close", "go away", "that's all",
                    "dismiss", "exit", "i'm good", "no thanks"]
# Things nobody asked ccNC to do: the model learns a place for them, so they don't land on the nearest action.
I["other"] = [
    "tell me a joke", "who won the game last night", "what is the meaning of life", "how tall is the eiffel tower",
    "send a message to john", "call my mom", "read my messages", "what's the capital of france", "order a pizza",
    "book a table for two", "what's the stock price of apple", "translate hello to french", "set an alarm for 7",
    "remind me to buy milk", "how old is the president", "sing me a song", "what's on my calendar", "who are you",
    "are you alive", "lock the doors", "open the trunk", "roll down the window", "open the sunroof", "honk the horn",
    "turn on the headlights", "what's my tire pressure", "how much range do i have", "what's 15 times 7",
    "the quick brown fox", "um", "uh", "hmm", "okay", "yeah", "what", "huh", "i think so", "maybe later",
    # near misses: other controls, volume, the screen, negations
    "volume up", "turn up the volume", "volume down", "turn down the volume", "turn down the radio", "turn up the radio",
    "louder", "quieter please", "mute", "turn off the screen", "screen off", "turn the display off", "brightness up",
    "dim the screen", "shut up", "i'm not cold", "im not cold", "i'm not hot", "it's not cold", "it's not too warm",
    "don't turn on the heat", "leave the temperature", "the temperature is fine", "i'm fine", "never mind the heat",
    "turn off the lights", "turn on the wipers", "open the window", "turn off the engine", "start the car",
    "how fast am i going", "what's the speed limit", "what's my battery level", "turn on the high beams",
    # requests about someone or something ccNC can't act on: {f} is a name or topic
    "call {f}", "text {f}", "send a message to {f}", "who is {f}", "how do you spell {f}", "what does {f} mean",
    "remind me to call {f}", "email {f}",
    # lost things aren't places to search for
    "find my phone", "where is my car", "where are my keys", "where did i park", "find my keys", "where's my wallet",
]

# added with the climate read-back (fan levels said outright, "how do i get to ...")
I["climate.fan_down"] += [p.format(n) for n in ["one", "two", "three", "four"] for p in ["turn the fan down to {}", "lower the fan to {}"]]
I["nav.work"] += ["how do i get to work", "how do i get to the office"]
I["nav.home"] += ["how do i get home", "how do i get back home"]
I["other"] += ["play a podcast about {f}", "find a podcast about {f}"]
I["chat.thanks"] += ["thanks", "thanks", "thanks", "thank you", "thank you"]   # one word alone: weighted up, it was below the bar
I["nav.place"] += ["find a pizza place", "find a coffee shop", "find a burger place", "find a sushi place", "find a taco place"]
I["other"] += ["roll down the windows", "close the windows", "open the windows", "roll up the windows", "open the sunroof"]
