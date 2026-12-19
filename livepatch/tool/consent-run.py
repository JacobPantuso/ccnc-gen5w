#!/usr/bin/env python3
"""Runs SystemUI's ConsentScreen.handleMessage (CEEV.CAN 250818 file offsets) out of an odex in a small interpreter.

  consent-run.py <stock.odex> <patched.odex> [<first version's output> [<2.1 version's output>]]

Calls into other code are recorded, not run. Checked: message -1 with and without a root view and with the early
camera / reverse flags on and off, message 4 (gate yes / no), and that every other message does exactly what stock does
(debug log lines aside: Slog.d and the StringBuilder that makes its text). The first version must fail with the null root
view: that is the crash this test is there for. The 2.1 version must show the screen in reverse: the car bug this
version fixes. Exit 0 when everything holds.
"""
import struct, sys

INSNS = 0x35ba8                                     # handleMessage's first code unit
THIS, MSGREG, REGS = 9, 10, 11
LOG, GATE, CONFIRM, SETVIS = 0x0593, 0x09ff, 0x09ef, 0x0661       # method ids: Slog.d, gate()Z, confirm()V, View.setVisibility
WHAT, ROOT = 0x30, 0xbc                             # iget-quick offsets: Message.what, the root view
EARLY, REVERSE = 0xd0, 0x140                        # iget-quick offsets: mIsEarlyCamOn, mIsReverseOn (as the gate reads them)
POST, SB = 0x09cb, 0x042a                           # the delayed-message helper a(IJ)V; type StringBuilder


class NPE(Exception):
    pass


def run(d, what, root, gate=1, dflt=0, early=0, reverse=0):
    """-> (return value, [calls]); dflt: what other calls and int / boolean fields answer"""
    u = lambda p: struct.unpack_from('<H', d, INSNS + 2 * p)[0]
    s16 = lambda p: struct.unpack_from('<h', d, INSNS + 2 * p)[0]
    s32 = lambda p: struct.unpack_from('<i', d, INSNS + 2 * p)[0]
    v = [None] * REGS
    v[THIS], v[MSGREG] = 'this', 'msg'
    pc, res, calls, wide = 0, None, [], False
    for _ in range(2000):
        w = u(pc); op = w & 255; A = w >> 8; a, b = A & 15, A >> 4
        if op == 0x00: pc += 1
        elif op == 0x01 or op == 0x07: v[a] = v[b]; pc += 1
        elif op == 0x12: v[a] = b - 16 if b > 7 else b; pc += 1
        elif op == 0x13: v[A] = s16(pc + 1); pc += 2
        elif op == 0x14: v[A] = s32(pc + 1); pc += 3
        elif op == 0x16: v[A] = s16(pc + 1); v[A + 1] = 'hi'; pc += 2
        elif op == 0x1a: v[A] = 'str%x' % u(pc + 1); pc += 2
        elif op == 0x22: v[A] = 'sb' if u(pc + 1) == SB else 'new%x' % u(pc + 1); pc += 2
        elif op == 0x0a: v[A] = res; pc += 1
        elif op == 0x0c: v[A] = res if isinstance(res, str) else 'objret'; pc += 1     # an object: never null here
        elif op == 0x0b: v[A] = res; v[A + 1] = 'hi'; pc += 1
        elif op == 0x0f: return v[A], calls
        elif op == 0x28: pc += A - 256 if A > 127 else A
        elif op == 0x29: pc += s16(pc + 1)
        elif 0x32 <= op <= 0x37:
            x, y = v[a], v[b]
            t = {0x32: x == y, 0x33: x != y}.get(op)
            assert t is not None, 'if %x' % op
            pc += s16(pc + 1) if t else 2
        elif op in (0x38, 0x39):
            z = v[A] is None or v[A] == 0
            pc += s16(pc + 1) if z == (op == 0x38) else 2
        elif op == 0x2b:
            p = pc + s32(pc + 1); n = u(p + 1); k = v[A] - s32(p + 2)
            pc += s32(p + 4 + 2 * k) if 0 <= k < n else 3
        elif op in (0x52, 0x54, 0x55, 0xf2, 0xf4):                              # iget*
            if v[b] is None: raise NPE('field of null at unit 0x%x' % pc)
            off = u(pc + 1)
            if v[b] == 'copy' and op == 0xf2 and off == WHAT: v[a] = what
            elif v[b] == 'this' and op == 0xf4 and off == ROOT: v[a] = root
            elif v[b] == 'this' and op == 0xf2 and off == EARLY: v[a] = early
            elif v[b] == 'this' and op == 0xf2 and off == REVERSE: v[a] = reverse
            elif op in (0x54, 0xf4): v[a] = 'obj%x' % off
            else: v[a] = dflt
            pc += 2
        elif op in (0x59, 0x5b, 0x5c, 0xf5, 0xf7): calls.append(('put', u(pc + 1), v[a])); pc += 2
        elif 0x6e <= op <= 0x72 or 0xf8 <= op <= 0xfa:                          # invoke
            n, g, m = w >> 12, A & 15, u(pc + 1)
            r = [u(pc + 2) >> 4 * i & 15 for i in range(4)] + [g]
            args = [v[x] for x in r[:n]]
            if op != 0x71 and (args[0] is None or args[0] == 0): raise NPE('call on null at unit 0x%x' % pc)
            if m == GATE and op == 0x70: calls.append(('gate',)); res = gate
            elif pc == 0x9: res = 'copy'                                        # Message.obtain(msg)
            elif op == 0x71 and m == LOG: res = 0
            elif args and args[0] == 'sb': res = 'sb'                          # the log text: StringBuilder.<init>, append, toString
            else: calls.append((hex(op), hex(m), tuple(args))); res = dflt
            pc += 3
        else: raise AssertionError('opcode %02x at unit 0x%x' % (op, pc))
    raise AssertionError('endless loop')


def main():
    stock, new = open(sys.argv[1], 'rb').read(), open(sys.argv[2], 'rb').read()
    show = [(hex(0x6e), hex(SETVIS), ('root', 0))]
    again = [(hex(0x70), hex(POST), ('this', -1, 1000, 'hi'))]
    confirm = [(hex(0x70), hex(CONFIRM), ('this',))]
    for e, r in ((0, 0), (1, 0), (0, 1), (1, 1)):
        assert run(stock, -1, 'root', early=e, reverse=r) == (0, []) and run(stock, -1, None, early=e, reverse=r) == (0, []), 'stock ignores -1'
        assert run(new, -1, None, early=e, reverse=r) == (0, []), 'message -1, screen closed: nothing'
        assert run(new, -1, 'root', early=e, reverse=r) == (0, again if e or r else show), 'message -1, screen open, early cam %d, reverse %d' % (e, r)
    print('  message -1: root null -> nothing; early camera or reverse on -> -1 again in 1000 ms, root view stays invisible;')
    print('              both off -> setVisibility(VISIBLE)')
    for root in (None, 'root'):
        for e, r in ((0, 0), (1, 1)):
            assert run(stock, 1, root, early=e, reverse=r) == run(new, 1, root, early=e, reverse=r) == (1, confirm), 'message 1'
            assert run(new, 4, root, gate=1, early=e, reverse=r) == (1, [('gate',)] + confirm), 'message 4, gate yes'
            assert run(new, 4, root, gate=0, early=e, reverse=r) == (0, [('gate',)]), 'message 4, gate no'
            for k in (2, 3, 5, 6, 7, 8, 9, 10):
                for x in (0, 1):
                    got = run(new, k, root, dflt=x, early=e, reverse=r)
                    assert got == run(stock, k, root, dflt=x, early=e, reverse=r) and got[0] == 1 and got[1], 'message %d' % k
            for k in (0, 11, 99):
                assert run(new, k, root, early=e, reverse=r) == (0, [] if not root else again if e or r else show), 'message %d' % k
    print('  message 1: confirm(); 4: gate, then confirm() only on yes; 2, 3, 5-10: same calls and result as stock')
    if len(sys.argv) > 3:
        old = open(sys.argv[3], 'rb').read()
        assert run(old, -1, 'root') == (0, show)
        try: run(old, -1, None)
        except NPE as e: print('  first version, root null: NullPointerException (%s), as on the car' % e)
        else: raise AssertionError('the first version should have crashed')
    if len(sys.argv) > 4:
        prev = open(sys.argv[4], 'rb').read()
        assert run(prev, -1, None, reverse=1) == (0, [])
        assert run(prev, -1, 'root', reverse=1) == run(prev, -1, 'root', early=1) == (0, show)
        print('  2.1 version, reverse or early camera on: setVisibility(VISIBLE) over the camera picture, as on the car')


main()
