# The phone's map in ccNC Home's Map card

ccNC Home's Map card can show a map another app draws, such as the second CarPlay display HomeRoute asks the phone for.
This is Home's side of it, version 1. It follows the contract proposed in HomeRoute's launcher guide; no published
HomeRoute speaks it yet. Without a renderer the card shows the car's own navigation (`StockMap`), or a plain drawing.

- The renderer lives in a system process (uid 1000; HomeRoute runs in the CarPlay app). Home checks the caller's uid on
  every call.
- It binds `dev.ccnc.home/.MapHost` by name, after its owner agreed to it and it has checked that this is the ccNC Home
  it trusts (package, signing certificate). It decides; Home only offers a place to draw.
- Only pictures go through here.

| Binder | Code | Call | Parcel after the interface token |
|---|---|---|---|
| Home, `dev.ccnc.home.IMapHost` | 1 | `offer(version, sink)` | int version (1), strong binder sink. Reply: int version, 0 = not taken |
| Renderer, `dev.ccnc.home.IMapSink` (one-way) | 1 | `attach(owner, generation, surface, w, h)` | strong binder owner, int generation, int 1, Surface, int w, int h |
| | 2 | `detach(owner, generation)` | strong binder owner, int generation |
| Home, `dev.ccnc.home.IMapOwner` (one-way) | 1 | `state(generation, result)` | int generation, int result |

Results: 0 waiting, 1 visible, 2 hidden, 3 busy, 4 denied, 5 failed.

- A new offer replaces the one before. Busy, denied and failed mean no until the next offer; the card goes to the car's map.
- The surface is 832 x 720 whatever the card's size; Home scales it and keeps its shape.
- Home attaches only while its Map card is fully on screen: in front, on that page, no cards being moved, no valet screen.
  It detaches on every way out, and each attach has a new, larger generation. States for an older one are ignored.
- The picture is uncovered after `visible` and the first frame, and covered at once on `hidden`, detach or the renderer's death.

Off the car: a debug build takes any caller, so a test app can stand in for the renderer.
Tests: `ccnc-home/test/expanded-widgets-test.sh`.
