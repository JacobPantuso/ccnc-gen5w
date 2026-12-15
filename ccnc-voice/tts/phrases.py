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
"""

COLOURS = ["Polar White", "Moon White", "Ice Blue", "Ocean Blue", "Jade Green", "Orchid Green", "Freesia Yellow",
           "Sunrise Red", "Aurora Purple", "Lightning Violet", "Red", "Orange", "Yellow", "Green", "Blue", "Purple",
           "White", "Pink"]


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
    for c in COLOURS:
        lines.append("I've set the ambient light to %s." % c)
    # the clock, as a 12-hour unit says it
    for h in range(1, 13):
        for m in range(60):
            for ap in ("AM", "PM"):
                lines.append("It's %d:%02d %s." % (h, m, ap))
    seen = set()
    for l in lines:
        if l not in seen:
            seen.add(l)
            print(l)


if __name__ == "__main__":
    main()
