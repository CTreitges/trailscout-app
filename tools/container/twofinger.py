"""Zwei-Finger-Drehung im Redroid-Container über den scrcpy-Server (Steuer-Socket, ohne Video).

  python3 tools/container/twofinger.py <winkel_grad> [cx cy radius [nachziehen_px]]

Mit nachziehen_px zieht der letzte Finger nach dem Abheben des anderen noch so viele Bildpunkte nach unten (Griff mit
zwei Fingern, der in ein Verschieben ausläuft; mit kleinem Winkel bleibt er unter der Dreh-Schwelle von 15°).

Voraussetzung (docs/setup.md): scrcpy-Server läuft im Container mit control=true, video=false, und
`adb forward tcp:27183 localabstract:scrcpy`. Nachricht INJECT_TOUCH_EVENT (scrcpy 5.0.1): 32 Byte big-endian.
"""
import math
import socket
import struct
import sys
import time

WIDTH, HEIGHT = 1080, 2424
DOWN, UP, MOVE = 0, 1, 2


def touch(action: int, pointer: int, x: float, y: float) -> bytes:
    return struct.pack(">BBqiiHHHii", 2, action, pointer, int(x), int(y), WIDTH, HEIGHT, 0xFFFF, 0, 0)


def finger_positions(deg: float, cx: float, cy: float, r: float) -> list[tuple[float, float]]:
    a = math.radians(deg)
    return [(cx - r * math.cos(a), cy - r * math.sin(a)), (cx + r * math.cos(a), cy + r * math.sin(a))]


def trail_positions(x: float, y: float, trail: float, steps: int = 10) -> list[tuple[float, float]]:
    """Weg des letzten Fingers, nachdem der andere oben ist: [trail] Bildpunkte nach unten in [steps] Schritten."""
    return [(x, y + trail * i / steps) for i in range(1, steps + 1)] if trail else []


def main(argv: list[str] | None = None) -> int:
    args = [float(a) for a in (sys.argv[1:] if argv is None else argv)]
    angle = args[0]
    cx = args[1] if len(args) > 1 else 540
    cy = args[2] if len(args) > 2 else 1100
    r = args[3] if len(args) > 3 else 220
    trail = args[4] if len(args) > 4 else 0
    with socket.create_connection(("127.0.0.1", 27183)) as s:
        (x0, y0), (x1, y1) = finger_positions(0, cx, cy, r)
        s.sendall(touch(DOWN, 10, x0, y0))
        time.sleep(0.03)
        s.sendall(touch(DOWN, 11, x1, y1))
        steps = 30
        for i in range(1, steps + 1):
            (x0, y0), (x1, y1) = finger_positions(angle * i / steps, cx, cy, r)
            s.sendall(touch(MOVE, 10, x0, y0) + touch(MOVE, 11, x1, y1))
            time.sleep(0.03)
        s.sendall(touch(UP, 11, x1, y1))
        time.sleep(0.03)
        for x, y in trail_positions(x0, y0, trail):
            s.sendall(touch(MOVE, 10, x, y))
            time.sleep(0.03)
            x0, y0 = x, y
        s.sendall(touch(UP, 10, x0, y0))
        time.sleep(0.3)
    print(f"gedreht um {angle} Grad" + (f", letzter Finger {trail:g} px nachgezogen" if trail else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
