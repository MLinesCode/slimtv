"""Generador de códigos QR mínimo: port directo de launcher/.../Qr.java (modo byte, corrección M,
versiones 1 a 9). Sin dependencias, igual que el launcher."""

ECC_PER_BLOCK = [0, 10, 16, 26, 18, 24, 16, 18, 22, 22]
NUM_BLOCKS = [0, 1, 1, 1, 2, 2, 4, 4, 4, 5]


def _raw_modules(ver):
    r = (16 * ver + 128) * ver + 64
    if ver >= 2:
        align = ver // 7 + 2
        r -= (25 * align - 10) * align - 55
        if ver >= 7:
            r -= 36
    return r


def _data_codewords(ver):
    return _raw_modules(ver) // 8 - ECC_PER_BLOCK[ver] * NUM_BLOCKS[ver]


def _mul(x, y):
    z = 0
    for i in range(7, -1, -1):
        z = ((z << 1) ^ ((z >> 7) * 0x11D)) & 0x1FF
        z ^= ((y >> i) & 1) * x
    return z & 0xFF


def _rs_divisor(degree):
    r = [0] * degree
    r[-1] = 1
    root = 1
    for _ in range(degree):
        for j in range(degree):
            r[j] = _mul(r[j], root)
            if j + 1 < degree:
                r[j] ^= r[j + 1]
        root = _mul(root, 2)
    return r


def _rs_remainder(data, divisor):
    r = [0] * len(divisor)
    for b in data:
        factor = b ^ r[0]
        r = r[1:] + [0]
        for i in range(len(r)):
            r[i] ^= _mul(divisor[i], factor)
    return r


class _Qr:
    def __init__(self, version):
        self.size = version * 4 + 17
        self.modules = [[False] * self.size for _ in range(self.size)]
        self.function = [[False] * self.size for _ in range(self.size)]

    def set(self, x, y, dark):
        self.modules[y][x] = dark
        self.function[y][x] = True

    def draw_function_patterns(self, version):
        n = self.size
        for i in range(n):
            self.set(6, i, i % 2 == 0)
            self.set(i, 6, i % 2 == 0)
        self.finder(3, 3)
        self.finder(n - 4, 3)
        self.finder(3, n - 4)
        pos = self.alignment_positions(version)
        for i in range(len(pos)):
            for j in range(len(pos)):
                corner = (i == 0 and j == 0) or (i == 0 and j == len(pos) - 1) or (i == len(pos) - 1 and j == 0)
                if not corner:
                    self.alignment(pos[i], pos[j])
        self.draw_format(0)
        if version >= 7:
            rem = version
            for _ in range(12):
                rem = (rem << 1) ^ ((rem >> 11) * 0x1F25)
            bits = version << 12 | rem
            for i in range(18):
                b = ((bits >> i) & 1) != 0
                a, c = n - 11 + i % 3, i // 3
                self.set(a, c, b)
                self.set(c, a, b)

    def finder(self, x, y):
        for dy in range(-4, 5):
            for dx in range(-4, 5):
                d = max(abs(dx), abs(dy))
                xx, yy = x + dx, y + dy
                if 0 <= xx < self.size and 0 <= yy < self.size:
                    self.set(xx, yy, d != 2 and d != 4)

    def alignment(self, x, y):
        for dy in range(-2, 3):
            for dx in range(-2, 3):
                self.set(x + dx, y + dy, max(abs(dx), abs(dy)) != 1)

    def alignment_positions(self, ver):
        if ver == 1:
            return []
        n = ver // 7 + 2
        step = (ver * 8 + n * 3 + 5) // (n * 4 - 4) * 2
        r = [0] * n
        r[0] = 6
        p = self.size - 7
        for i in range(n - 1, 0, -1):
            r[i] = p
            p -= step
        return r

    def draw_format(self, mask):
        n = self.size
        rem = mask
        for _ in range(10):
            rem = (rem << 1) ^ ((rem >> 9) * 0x537)
        bits = (mask << 10 | rem) ^ 0x5412
        bit = lambda i: ((bits >> i) & 1) != 0
        for i in range(6):
            self.set(8, i, bit(i))
        self.set(8, 7, bit(6))
        self.set(8, 8, bit(7))
        self.set(7, 8, bit(8))
        for i in range(9, 15):
            self.set(14 - i, 8, bit(i))
        for i in range(8):
            self.set(n - 1 - i, 8, bit(i))
        for i in range(8, 15):
            self.set(8, n - 15 + i, bit(i))
        self.set(8, n - 8, True)

    def with_ecc(self, ver, data):
        blocks, ecc, raw = NUM_BLOCKS[ver], ECC_PER_BLOCK[ver], _raw_modules(ver) // 8
        short_blocks, short_len = blocks - raw % blocks, raw // blocks
        divisor = _rs_divisor(ecc)
        all_blocks, k = [], 0
        for i in range(blocks):
            ln = short_len - ecc + (0 if i < short_blocks else 1)
            dat = data[k:k + ln]
            k += ln
            block = dat + [0] * (short_len + 1 - ln - ecc) + _rs_remainder(dat, divisor)
            all_blocks.append(block)
        out = []
        for i in range(short_len + 1):
            for j in range(blocks):
                if i != short_len - ecc or j >= short_blocks:
                    out.append(all_blocks[j][i])
        return out

    def draw_codewords(self, data):
        i, n = 0, self.size
        right = n - 1
        while right >= 1:
            if right == 6:
                right = 5
            for vert in range(n):
                for j in range(2):
                    x = right - j
                    upward = ((right + 1) & 2) == 0
                    y = n - 1 - vert if upward else vert
                    if not self.function[y][x] and i < len(data) * 8:
                        self.modules[y][x] = ((data[i >> 3] >> (7 - (i & 7))) & 1) != 0
                        i += 1
            right -= 2

    def apply_mask(self, mask):
        fns = [
            lambda x, y: (x + y) % 2 == 0,
            lambda x, y: y % 2 == 0,
            lambda x, y: x % 3 == 0,
            lambda x, y: (x + y) % 3 == 0,
            lambda x, y: (x // 3 + y // 2) % 2 == 0,
            lambda x, y: x * y % 2 + x * y % 3 == 0,
            lambda x, y: (x * y % 2 + x * y % 3) % 2 == 0,
            lambda x, y: ((x + y) % 2 + x * y % 3) % 2 == 0,
        ]
        f = fns[mask]
        for y in range(self.size):
            row, fn = self.modules[y], self.function[y]
            for x in range(self.size):
                if not fn[x] and f(x, y):
                    row[x] = not row[x]

    def penalty(self):
        m, n = self.modules, self.size
        p = dark = 0
        for a in range(n):
            run_row = run_col = 1
            for b in range(1, n):
                if m[a][b] == m[a][b - 1]:
                    run_row += 1
                    p += 3 if run_row == 5 else 1 if run_row > 5 else 0
                else:
                    run_row = 1
                if m[b][a] == m[b - 1][a]:
                    run_col += 1
                    p += 3 if run_col == 5 else 1 if run_col > 5 else 0
                else:
                    run_col = 1
        for y in range(n):
            for x in range(n):
                if m[y][x]:
                    dark += 1
                if x < n - 1 and y < n - 1:
                    c = m[y][x]
                    if c == m[y][x + 1] and c == m[y + 1][x] and c == m[y + 1][x + 1]:
                        p += 3
        total = n * n
        p += (abs(dark * 20 - total * 10) + total - 1) // total * 10
        return p


def encode(text):
    """Matriz [fila][columna]; True = módulo oscuro."""
    data = text.encode("utf-8")
    version = 1
    while version <= 9 and _data_codewords(version) < (4 + 8 + len(data) * 8 + 7) // 8:
        version += 1
    if version > 9:
        raise ValueError("texto demasiado largo para el QR")
    capacity = _data_codewords(version) * 8
    bits = []

    def add(value, n):
        for i in range(n - 1, -1, -1):
            bits.append((value >> i) & 1)

    add(4, 4)
    add(len(data), 8)
    for b in data:
        add(b, 8)
    add(0, min(4, capacity - len(bits)))
    add(0, (8 - len(bits) % 8) % 8)
    pad = 0xEC
    while len(bits) < capacity:
        add(pad, 8)
        pad ^= 0xEC ^ 0x11
    codewords = [int("".join(map(str, bits[i:i + 8])), 2) for i in range(0, len(bits), 8)]

    q = _Qr(version)
    q.draw_function_patterns(version)
    q.draw_codewords(q.with_ecc(version, codewords))
    best, best_penalty = 0, None
    for m in range(8):
        q.apply_mask(m)
        q.draw_format(m)
        p = q.penalty()
        if best_penalty is None or p < best_penalty:
            best, best_penalty = m, p
        q.apply_mask(m)
    q.apply_mask(best)
    q.draw_format(best)
    return q.modules


def svg(text, quiet=4):
    """El QR como SVG en blanco y negro, listo para meter en la página de la TV."""
    m = encode(text)
    n = len(m) + quiet * 2
    path = "".join(f"M{x + quiet} {y + quiet}h1v1h-1z" for y, row in enumerate(m) for x, d in enumerate(row) if d)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {n} {n}" shape-rendering="crispEdges">'
            f'<rect width="{n}" height="{n}" fill="#fff"/><path d="{path}" fill="#000"/></svg>')
