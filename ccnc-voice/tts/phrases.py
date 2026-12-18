#!/usr/bin/env python3
"""
The replies ccNC Voice can say that are known ahead of time, one per line, for tts/prerender.py: they are rendered on
the computer at build time and play at once on the unit. Keep it in step with the replies in Act.java and the ccNC
apps' VoiceReceivers (climate, home, navi). A reply missing here still works: the unit makes it (slowly on the car's
CPU) and keeps it for next time.
"""

FIXED = """
Sorry, I didn't catch that.
Sorry, I can't help with that yet.
Which colour would you like?
What should I change?
Which seat?
Which window?
Where would you like to go?
Hi! What can I do?
You're welcome.
Try "heat my seat", "take me home" or "make the lights blue".
That didn't work.
Done.
Which app?
That app isn't installed.
That didn't open.
I don't have an arrival time yet.
You've arrived.
No route is set.
The weather isn't available right now.
That needs the latest ccNC Climate.
That needs the latest ccNC Ambient Light.
That needs the latest ccNC Navigation.
Climate didn't answer.
Ambient Light didn't answer.
Navigation didn't answer.
The car didn't take that.
I can't change the rear temperature.
I couldn't read the car's temperature, so I didn't change it.
I've turned the A/C on.
I've turned the A/C off.
I've turned the climate on, in Auto.
I've turned the climate off.
I can't change the rear defroster.
I've turned on the front defrost.
I've turned off the front defrost.
Where would you like the air: face, feet or both?
Where would you like the air instead?
I've set the air to your face.
I've set the air to your face and feet.
I've set the air to your feet.
I've set the air to your feet and the windshield.
I've set the air to the windshield.
I've turned the fan up.
I've turned the fan down.
The fan is already off.
I can't do that with the climate yet.
I've turned on the heated steering wheel.
I've turned off the heated steering wheel.
I've turned off your seat ventilation.
I've turned off your seat heat.
That colour isn't one of the car's.
Taking you home.
Taking you to work.
I've cancelled the route.
I can't do that with navigation yet.
The route didn't start.
Vehicle control is off in ccNC Climate.
This car's climate is set with its own buttons.
What temperature would you like?
This car doesn't have a heated steering wheel.
The ambient light didn't answer.
This car's ambient light colour can't be changed here.
The navigation app isn't available.
Home isn't set in ccNC Navigation.
Work isn't set in ccNC Navigation.
The map didn't open.
I couldn't find a charger nearby.
I've requested the vehicle to enable preconditioning. It may take about 2 minutes to activate.
I've stopped battery preconditioning.
Battery preconditioning isn't on.
Battery preconditioning is already on.
Battery conditioning mode is off in Setup.
Turn the car on first.
I can't do that with Setup yet.
That needs the latest ccNC Setup.
Setup didn't answer.
I didn't catch that.
All the windows are closed.
The back windows can only be moved with their switches.
Some windows are open.
The car needs to be on to move the windows.
I can't reach the windows.
I've turned on Sync. The passenger side follows yours.
I've turned off Sync.
This car has one temperature for everyone.
I've set the climate to the driver only.
I've turned off Driver Only.
This car doesn't have Driver Only.
Speech recognition isn't available.
The microphone isn't available.
Voice isn't available.
Voice needs the microphone.
"""

COLOURS = ["Polar White", "Moon White", "Ice Blue", "Ocean Blue", "Jade Green", "Orchid Green", "Freesia Yellow",
           "Sunrise Red", "Aurora Purple", "Lightning Violet", "Red", "Orange", "Yellow", "Green", "Blue", "Purple",
           "White", "Pink"]


WINDOWS = ["your window", "the passenger window", "the front windows", "the back windows", "all the windows",
           "the back left window", "the back right window"]


def temps():
    # every region's range (TempRange): 59-90 F, 15.5-32 C
    out = ["LO", "HI"] + ["%d°" % f for f in range(59, 91)]
    c = 15.5
    while c <= 32.0:
        out.append(("%d°" % c) if c == int(c) else ("%.1f°" % c))
        c += 0.5
    return out


def main():
    lines = [l for l in FIXED.strip().splitlines() if l.strip()]
    for whose in ("", "passenger "):
        for t in temps():
            lines.append("I've set the %stemperature to %s." % (whose, t))
            for d in ("up", "down"):
                lines.append("I've turned the %stemperature %s to %s." % (whose, d, t))
        for d in ("up", "down"):
            lines.append("I've turned the %stemperature %s." % (whose, d))
    for n in range(1, 9):
        lines.append("I've set the fan speed to %d." % n)
        lines.append("I've set the fan speed to %d, and turned off Auto." % n)
    for whose in ("seat", "passenger seat", "front seat", "rear seat"):
        for what in ("heat", "ventilation"):
            lines.append("I've turned off the %s %s." % (whose, what))
            for lv in ("low", "medium", "high"):
                lines.append("I've set the %s %s to %s." % (whose, what, lv))
    for what in ("heat", "ventilation"):
        lines.append("That seat doesn't have %s." % what)
        lines.append("These seats don't have %s." % what)
        for lv in ("low", "medium", "high"):
            lines.append("I've set your seat %s to %s." % (what, lv))
    for lv in ("low", "medium"):
        lines.append("I've turned your seat heat down to %s." % lv)
    for which in WINDOWS:
        lines.append("Closing %s." % which)
        lines.append("I couldn't open %s." % which)
        for how in ("", " a little", " halfway"):
            lines.append("Opening %s%s." % (which, how))
        one = which.endswith("window")
        lines.append("%s %s open." % (which[0].upper() + which[1:], "is" if one else "are"))
    for c in COLOURS:
        lines.append("I've set the ambient light to %s." % c)
    # the pieces replies built from times, dates, distances and the weather are said with (Act.java: Answer.say, each
    # piece marked off with |): "It's|5:42 PM.", "It's|Monday,|December 15th.", "You'll arrive at|5:42 PM. 12|kilometres
    # to go.", "It's|minus 2 degrees. Overcast. There's a 60 percent chance of rain.", "A high of|5 degrees."
    lines += ["It's", "You'll arrive at", "You're", "In", "Tomorrow.", "A high of", "A low of"]
    for h in range(1, 13):
        for m in range(60):
            for ap in ("AM", "PM"):
                lines.append("%d:%02d %s." % (h, m, ap))
    days = [31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
    for i, month in enumerate(["January", "February", "March", "April", "May", "June", "July", "August",
                               "September", "October", "November", "December"]):
        for d in range(1, days[i] + 1):
            lines.append("%s %d%s." % (month, d, "th" if 10 <= d % 100 <= 20 else {1: "st", 2: "nd", 3: "rd"}.get(d % 10, "th")))
    for w in ("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"):
        lines.append(w + ",")
    # CarPlay's distance left / to the next turn: whole numbers, and tenths below 20
    lines += [str(n) for n in range(1000)]
    lines += ["%d.%d" % (n, t) for n in range(20) for t in range(10)]
    for u in ("kilometres", "miles", "metres", "yards", "feet"):
        lines += [u + " to go.", u + " away.", u + ","]
    # the weather: every temperature either unit shows, its conditions (Act.CONDITION), the chance of rain
    for t in range(-60, 131):
        lines.append(("minus %d" % -t if t < 0 else "%d" % t) + " degrees.")
    for c in ("Clear", "Few clouds", "Broken clouds", "Overcast", "Cloudy, clearing later", "Clear, cloudy later",
              "Showers", "Rain", "Rain, clear later", "Snow", "Snow, clear later", "Sleet", "Sleet, clear later",
              "Thunderstorms", "Misty"):
        lines.append(c + ".")
    for n in range(40, 101):
        lines.append("There's a %d percent chance of rain." % n)
    seen = set()
    for l in lines:
        if l not in seen:
            seen.add(l)
            print(l)


if __name__ == "__main__":
    main()
