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
I["climate.sync"] = [
    "turn on sync", "sync on", "sync the climate", "sync the temperature", "sync the temperatures", "turn sync on",
    "turn off sync", "sync off", "turn sync off", "unsync the temperature", "stop syncing the climate",
    "match the passenger temperature to mine", "set the passenger to my temperature", "same temperature for everyone",
    "sync the passenger side", "enable sync", "disable sync", "climate sync on", "climate sync off",
]
I["climate.driver_only"] = [
    "set climate to driver only", "set the climate to driver only", "driver only", "driver only on", "turn on driver only",
    "turn off driver only", "driver only off", "climate for the driver only", "only the driver", "just the driver side",
    "air for the driver only", "switch to driver only", "make the climate driver only", "enable driver only",
    "disable driver only", "climate just for me",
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
I["ev.condition_on"] = [
    "start battery preconditioning", "turn on battery preconditioning", "precondition the battery", "warm up the battery",
    "start preconditioning", "turn on preconditioning", "precondition the battery for charging", "start battery conditioning",
    "turn on battery conditioning", "condition the battery", "get the battery ready for charging", "heat the battery",
    "warm the battery", "preheat the battery", "battery preconditioning on", "preconditioning on", "enable preconditioning",
    "enable battery preconditioning", "start conditioning the battery", "prepare the battery for fast charging",
    "can you precondition the battery", "warm up the battery for charging", "activate battery preconditioning",
    "activate preconditioning", "precondition",
]
I["ev.condition_off"] = [
    "stop preconditioning", "stop battery preconditioning", "turn off battery preconditioning", "turn off preconditioning",
    "cancel preconditioning", "cancel battery preconditioning", "preconditioning off", "battery preconditioning off",
    "stop warming the battery", "stop heating the battery", "stop battery conditioning", "turn off battery conditioning",
    "disable preconditioning", "deactivate preconditioning", "stop conditioning the battery", "don't precondition the battery",
]
# the recogniser's vocabulary has no "preconditioning": it writes "pre conditioning"
for _k in ("ev.condition_on", "ev.condition_off"):
    I[_k] = [x.replace("preconditioning", "pre conditioning") for x in I[_k]]
I["ev.condition_on"] += ["pre condition the battery", "start pre conditioning the battery", "battery conditioning",
                         "pre heat the battery", "turn on the battery heater"]
I["ev.condition_off"] += ["stop the battery heater", "turn off the battery heater"]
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
    "remind me to buy milk", "how old is the president", "tell me a story", "what's on my calendar", "who are you",
    "are you alive", "lock the doors", "open the trunk", "open the sunroof", "honk the horn",
    "turn on the headlights", "what's my tire pressure", "how much range do i have", "what's 15 times 7",
    "the quick brown fox", "um", "uh", "hmm", "okay", "yeah", "what", "huh", "i think so", "maybe later",
    # near misses: other controls, volume, the screen, negations
    "volume up", "turn up the volume", "volume down", "turn down the volume", "turn down the radio", "turn up the radio",
    "louder", "quieter please", "mute", "turn off the screen", "screen off", "turn the display off", "brightness up",
    "dim the screen", "shut up", "i'm not cold", "im not cold", "i'm not hot", "it's not cold", "it's not too warm",
    "don't turn on the heat", "leave the temperature", "the temperature is fine", "i'm fine", "never mind the heat",
    "turn off the lights", "turn on the wipers", "turn off the engine", "start the car",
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
I["other"] += ["open the sunroof", "close the sunroof", "open the sunshade", "close the sunshade", "tilt the sunroof"]

# windows (the body control module's window command; ccNC Voice Windows.java)
I["window.open"] = [
    "open my window", "open the window", "roll down my window", "roll the window down", "put the window down",
    "crack the window", "crack my window", "open the window a bit", "open my window a little", "open my window halfway",
    "open the passenger window", "roll down the passenger window", "open the back windows", "open the rear windows",
    "open all the windows", "roll down all the windows", "lower the windows", "open the windows", "windows down",
    "window down", "open the front windows", "open the back left window", "open the rear right window",
    "put the windows down halfway", "open the passenger window a crack", "roll down the window", "roll down the windows",
    "let some fresh air in", "open the windows a little", "crack the windows", "lower my window", "open the driver window",
    "open the driver rear window", "open the window behind me", "open the passenger rear window", "open the driver side rear window",
    "roll down the window behind the passenger", "open the rear left window", "open the rear right window",
]
I["window.close"] = [
    "close my window", "close the window", "roll up my window", "roll the window up", "put the window up",
    "close the passenger window", "close the back windows", "close the rear windows", "close all the windows",
    "roll up all the windows", "raise the windows", "shut the windows", "close the windows", "windows up", "window up",
    "close the front windows", "close the rear left window", "roll up the windows", "shut my window", "raise my window",
    "close the driver window", "put the windows up", "close the back right window",
]
I["query.windows"] = [
    "are my windows closed", "are the windows open", "is a window open", "did i leave a window open",
    "are all the windows up", "is my window open", "which windows are open", "check the windows", "are the windows down",
    "are the windows closed", "is the passenger window open", "are the back windows open", "are any windows open",
]

# ---- 1.0.1: more ways to say each thing ----
I["climate.temp_set"] += [
    "set the {s} temperature to {t}", "can you set the temperature to {t}", "i'd like it at {t}",
    "put the temperature on {t}", "bring the temperature to {t}", "bring it to {t}", "i want {t} degrees",
    "set the climate to {t}", "set the heat to {t} degrees", "make the temperature {t}", "drop the temperature to {t}",
    "raise the temperature to {t}", "lower it to {t}", "turn it up to {t}", "turn it down to {t}",
    "turn the heat up to {t}", "turn the ac down to {t}", "set my side to {t}", "set the passenger side to {t}",
    "the passenger wants {t}", "{s} side {t} degrees", "change it to {t}", "set it at {t} degrees",
]
I["climate.warmer"] += [
    "it's freezing in here", "it's freezing", "i'm chilly", "warm it up in here", "can you warm it up", "heat it up",
    "crank the heat", "more heat please", "turn the heat up a bit", "a couple degrees warmer", "a degree warmer",
    "make it a bit warmer", "make it a little warmer", "make it hotter", "hotter", "warmer", "it's too cold",
    "it's a bit cold", "it's kind of cold", "it's cold", "the passenger is cold", "my wife is cold",
    "make the passenger side warmer", "warm up the passenger side", "bump up the heat", "raise the heat",
    "increase the heat", "turn up the {s} side", "{s} side warmer", "it's cold in the car", "warm up the cabin",
]
I["climate.cooler"] += [
    "it's roasting in here", "it's roasting", "it's too hot", "it's hot", "it's a bit warm", "it's kind of hot",
    "make it colder", "colder", "cooler", "a degree cooler", "a couple degrees cooler", "make it a bit cooler",
    "make it a little cooler", "cool it down a bit", "cool it off", "cool off the car", "the passenger is hot",
    "my wife is hot", "make the passenger side cooler", "cool down the passenger side", "turn down the {s} side",
    "{s} side cooler", "drop the temperature", "drop the temp", "it's hot in the car", "cool down the cabin",
]
I["climate.ac"] += [
    "turn the air conditioning on", "turn the air conditioning off", "air conditioner on", "air conditioner off",
    "kill the ac", "shut off the ac", "turn the ac back on", "switch the ac off", "switch the ac on", "i want the ac on",
    "put the air conditioning on", "start the ac", "stop the ac", "turn the a c on", "turn the a c off",
]
I["climate.power"] += [
    "turn the climate on", "turn the climate off", "shut off the climate", "climate control off", "climate control on",
    "turn the heat on", "turn the heating off", "heating off", "heating on", "put the climate on auto", "climate auto",
    "turn on auto climate", "turn the heater on", "shut off the heat",
]
I["climate.defrost"] += [
    "defrost the windows", "defog the windows", "clear the windows", "front defrost off", "defrost the front",
    "turn on the front defrost", "max defrost", "the windshield is fogging up", "i can't see out the window",
    "turn the defroster on", "turn the defroster off", "defog the front window",
]
I["climate.mode"] += [
    "air to my legs", "air on my legs", "air on the windshield", "blow air on the windshield", "air to the windshield",
    "air on my feet", "feet only", "face only", "air through the dash vents", "send the air down",
    "warm air to my feet", "aim the air at my face", "point the vents at my face", "air on my face and feet",
    "blow the air at my face", "air to the feet and windshield",
]
I["climate.fan_up"] += [
    "turn the fan up a bit", "more air please", "crank the fan", "blast the fan", "fan on high", "fan higher please",
    "increase the fan", "bump up the fan", "fan faster", "full fan", "fan all the way up", "turn up the blower",
    "blower up", "more airflow", "stronger fan", "the fan isn't strong enough", "turn the fan up to max",
]
I["climate.fan_down"] += [
    "turn the fan down a bit", "less air please", "fan on low", "fan lower please", "decrease the fan",
    "bump down the fan", "fan slower", "the fan is too strong", "the fan is too much", "turn down the blower",
    "blower down", "weaker fan", "fan all the way down", "turn the fan to low", "the fan is too noisy",
]
I["seat.heat"] += [
    "turn on the seat heaters", "turn on the seat warmers", "turn on my seat warmer", "seat warmers on",
    "seat warmers off", "seat heaters on", "seat heaters off", "turn on the front seat heaters",
    "set the front seat heaters to {l}", "set the seat heaters to {l}", "set the seat warmers to {l}",
    "turn on the heated seats", "turn the seat heat on", "turn the seat heater on", "turn the {s} seat heater on",
    "{s} seat warmer {l}", "{s} heated seat {l}", "turn on {s} seat warmer", "heat {s} seat", "heat up my seat",
    "warm up my seat", "warm up the seats", "can you heat my seat", "can you turn on my seat heater",
    "my seat is freezing", "my butt is freezing", "my back is cold", "heat the {s} seats", "heat both seats",
    "heat the front seats", "warm the front seats", "turn up my seat heat", "turn down my seat heat",
    "turn the seat heat up", "turn the seat heat down", "seat heat up", "seat heat down", "more seat heat",
    "less seat heat", "seat heater to {l}", "put the seat heater on {l}", "put my seat on {l}", "heated seat on",
    "heated seat off", "turn off the seat warmers", "turn off the heated seats", "turn off my seat heat",
    "turn off my seat warmer", "turn the seat heaters off", "front seat heaters {l}", "the front seat heaters on",
    "turn on the front seat warmers", "turn on the seat heater for {s}", "heat the passenger seat",
    "heated seats on {l}", "seat warmer {l}", "set my seat heater to {l}", "set the {s} seat heater to {l}",
]
I["seat.vent"] += [
    "turn on the seat coolers", "seat coolers on", "turn on the cooled seats", "turn on the ventilated seats",
    "turn on the seat fans", "seat fans off", "cool down my seat", "cool my butt", "set the seat ventilation to {l}",
    "set the seat cooling to {l}", "set the cooled seats to {l}", "{s} seat ventilation {l}", "{s} seat fan {l}",
    "vent my seat", "ventilate the {s} seat", "turn up my seat cooling", "turn down the seat cooling",
    "turn off the seat coolers", "turn off the cooled seats", "turn off the seat fans", "my butt is sweaty",
    "my seat is sweaty", "cool the front seats", "ventilate both seats", "front seat cooling {l}",
    "turn on the front seat fans", "set the front seat ventilation to {l}", "seat ventilation on", "seat ventilation off",
]
I["wheel.heat"] += [
    "turn on the wheel heater", "heat the wheel", "warm up the wheel", "steering wheel heater on",
    "steering wheel heater off", "turn off the heated wheel", "turn off the wheel heat", "the steering wheel is cold",
    "my hands are freezing", "can you heat the steering wheel", "turn the steering wheel heat on",
    "turn the steering wheel heat off", "wheel heat on", "turn on the steering wheel warmer", "heated steering wheel on",
]
I["ambient.color"] += [
    "set the lights to {c}", "change the lights to {c}", "lights {c}", "{c} lights", "turn the ambient lights {c}",
    "make the ambient light {c}", "change the ambient colour to {c}", "change the ambient color to {c}",
    "set the ambient color to {c}", "set the interior lighting to {c}", "i'd like {c} lighting", "{c} mood lighting",
    "switch the lights to {c}", "turn the lights {c}", "ambient lighting {c}", "make the interior lights {c}",
    "{c}", "{c} please", "{c} lights please",   # the answer to "Which colour would you like?"
]
I["nav.home"] += [
    "take us home", "go back home", "let's head home", "head back home", "bring me home", "navigate to home",
    "drive me home", "directions to my house", "i want to go home", "time to go home", "back home",
]
I["nav.work"] += [
    "take us to work", "bring me to work", "drive me to work", "head to the office", "directions to the office",
    "let's go to work", "i want to go to work", "navigate to my office", "take me to my office",
]
I["nav.place"] += [
    "drive me to {p}", "take us to {p}", "head to {p}", "navigate me to {p}", "get me to {p}", "i need to go to {p}",
    "i need directions to {p}", "can you take me to {p}", "let's head to {p}", "look for {p}",
]
I["nav.charger"] += [
    "find a charging station nearby", "i need a charger", "where's the closest charger",
    "where is the nearest charging station", "find me a charger", "take me to the nearest charger",
    "navigate to a charger", "i need to charge the car", "my battery is low find a charger", "find somewhere to charge",
    "show me chargers", "chargers nearby", "find a place to charge", "find a level 3 charger",
]
I["nav.cancel"] += [
    "stop the navigation", "cancel the trip", "end the trip", "cancel the directions", "stop directions",
    "turn off navigation", "turn off the directions", "end guidance", "cancel my route", "remove the destination",
]
I["query.eta"] += [
    "how long until we arrive", "how long till we get there", "how much time is left", "how much further",
    "how far to go", "when will we get there", "when will we arrive", "what time do we get there",
    "what time will i get there", "how long to go", "how many miles left", "how far are we", "when do we get there",
    "what's the eta", "when's the next turn",
]
I["query.weather"] += [
    "is it raining", "is it going to snow", "will it rain today", "will it rain tomorrow",
    "what's the weather going to be like", "how's the weather tomorrow", "how cold is it", "how hot is it",
    "what's the temperature out there", "is it sunny", "weather please", "what's the weather like tomorrow",
    "do i need a jacket",
]
I["query.time"] += [
    "what's the time now", "what time is it now", "what's the date today", "what day is today", "what is today's date",
    "what month is it", "tell me the date", "do you have the time",
]
I["media.play"] += [
    "play my music", "resume playing", "resume playback", "turn the music back on", "start the song", "play something",
    "unpause the music", "continue the song", "keep the music going", "put the music back on",
]
I["media.pause"] += [
    "pause the song", "pause playback", "stop the music please", "pause music", "quiet please", "turn off the music",
    "kill the music",
]
I["media.next"] += [
    "next one", "play the next track", "skip the song", "skip to the next song", "skip track", "skip song",
    "next please", "play something else", "change the track",
]
I["media.previous"] += [
    "previous", "go back a song", "play the previous song", "last track", "play the last track",
    "play that song again", "start the song over", "start this song over",
]
I["app.open"] += [
    "open up the {a}", "pull up {a}", "show the {a}", "open my {a}", "go to the {a} app", "can you open {a}",
    "put {a} on the screen", "display {a}", "let me see {a}",
]
I["ev.condition_on"] += [
    "get the battery warm", "warm up the battery before charging", "get the battery ready to charge",
    "prep the battery", "prep the battery for charging", "heat up the battery", "start heating the battery",
    "battery heating on", "turn on battery warming",
]
I["ev.condition_off"] += [
    "stop warming up the battery", "battery heating off", "turn off battery warming", "stop heating up the battery",
    "cancel the battery warm up", "no battery conditioning",
]
I["query.windows"] += [
    "is my window down", "are any windows down", "are the windows up", "is the passenger window down",
    "did i close the windows", "did i close my window", "are my windows up", "are all the windows closed",
]
I["window.open"] += [
    "lower the passenger window", "lower the driver window", "window down please", "can you open my window",
    "crack the passenger window", "open the window halfway", "open both front windows", "open the front windows halfway",
    "roll the windows down", "put the windows down", "get some fresh air in here", "open my window all the way",
    "roll my window down", "drop the window", "drop my window", "lower the window a bit", "open the passenger side window",
    "open the driver side window", "crack all the windows",
]
I["window.close"] += [
    "roll up the passenger window", "raise the passenger window", "close the window please", "can you close my window",
    "put my window up", "roll my window up", "close both front windows", "shut the passenger window",
    "close the driver side window", "close the passenger side window", "roll the windows up", "close all windows",
    "close the windows please", "close up the windows",
]
I["chat.hello"] += ["hey voice", "hello voice", "hi voice", "good afternoon", "howdy", "what's up"]
I["chat.thanks"] += ["thanks voice", "great", "awesome", "perfect", "that's perfect", "much appreciated",
                     "appreciate it", "thank you voice"]
I["chat.help"] += ["what can i ask", "what can i ask you", "what can you help with", "show me what you can do",
                   "what are my options", "help me"]
I["chat.cancel"] += ["never mind that", "cancel that", "stop listening", "that's it", "nothing thanks", "all done",
                     "i'm done", "no that's all", "bye", "goodbye"]
I["other"] += [
    "make it louder", "make it quieter", "turn the music up", "turn the music down", "turn the radio up",
    "turn the radio down", "louder please", "a bit louder", "a bit quieter", "brighter", "make the screen brighter",
    "make the screen darker", "dimmer", "turn up the brightness", "turn down the brightness", "volume",
    "i wasn't talking to you", "not you", "i'm talking to someone else", "sorry wrong button", "on my way",
]

# ---- 1.0.1: follow-ups ----
# A sentence that only makes sense after another ("higher", "turn it off", "and the passenger", "close it", "halfway"):
# Brain gives it the meaning of the command before it (FollowUp.java), or asks what to change. {n} is a level number.
I["follow"] = [
    # more / less
    "higher", "a bit higher", "a little higher", "go higher", "more", "a bit more", "a little more", "a little bit more",
    "even more", "some more", "more please", "turn it up", "turn it up a bit", "turn it up a little", "turn it up more",
    "turn it up a notch", "bump it up", "crank it up", "raise it", "increase it", "up", "up a bit", "up a little",
    "go up", "make it higher", "make it stronger", "stronger", "turn it all the way up", "turn them up",
    "lower", "a bit lower", "a little lower", "go lower", "less", "a bit less", "a little less", "a little bit less",
    "even less", "less please", "turn it down", "turn it down a bit", "turn it down a little", "turn it down a notch",
    "bump it down", "lower it", "decrease it", "reduce it", "down", "down a bit", "down a little", "go down",
    "make it lower", "make it weaker", "weaker", "not so much", "that's too much", "too much", "too strong",
    "tone it down", "turn it down more", "turn them down", "turn it all the way down",
    # on / off
    "turn it off", "switch it off", "shut it off", "turn that off", "switch that off", "off", "off please",
    "turn it off please", "that's enough", "kill it", "turn them off", "switch them off", "turn it on", "switch it on",
    "turn it back on", "turn that on", "on", "on please", "turn them on", "back on", "turn them back on",
    # a level
    "high", "on high", "to high", "set it to high", "put it on high", "make it high", "medium", "on medium",
    "to medium", "set it to medium", "put it on medium", "low", "on low", "to low", "set it to low", "put it on low",
    "max", "to max", "maximum", "set it to max", "the highest", "the lowest", "level {n}", "to level {n}",
    "put it on {n}", "set it to {n}", "{n}", "speed {n}",
    # another seat or side
    "and the passenger", "and the passenger too", "the passenger too", "passenger too", "the passenger as well",
    "for the passenger", "for the passenger too", "same for the passenger", "do the passenger", "do the passenger too",
    "the passenger side too", "and the passenger side", "and my wife's", "my wife's too", "and mine", "mine too",
    "me too", "and me", "same for me", "do mine", "do mine too", "and the driver", "the driver too",
    "the other one", "the other one too", "the other side", "the other side too", "and the other one",
    "do the other one", "do the other side", "the other seat", "the other seat too", "the other window",
    "both", "both of them", "both sides", "both seats", "do both", "both please", "for both of us", "for both",
    "just the passenger", "only the passenger", "just mine", "only mine", "just me", "only me", "just the driver",
    "the driver", "driver", "the driver's seat", "the driver side", "my seat", "my side", "the driver's",
    "the front too", "and the back", "the back too", "and my seat", "my seat too", "my seat as well", "and the seats",
    "the seats too", "the seat too", "and the seat", "the passenger seat too", "and the passenger seat",
    # windows
    "close it", "close it please", "shut it", "close it again", "close it back up", "roll it up", "roll it back up",
    "put it up", "put it back up", "open it", "open it again", "open it please", "roll it down", "put it down",
    "open it more", "open it a bit more", "open it all the way", "all the way", "halfway", "half way",
    "open it halfway", "just halfway", "only halfway", "just a crack", "just a bit", "just a little",
    "open it a crack", "open it a little", "open it a bit", "close them", "open them", "roll them up", "roll them down",
]
# one word alone: weighted up, as "thanks" above (it was below the bar to act)
I["follow"] += ["higher", "lower", "more", "less", "up", "down", "off", "on", "lower please", "higher please"] * 2
