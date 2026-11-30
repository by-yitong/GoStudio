#!/usr/bin/env python3
"""Convert the vscode-icons SVGs (32x32 viewBox, paths / shapes / gradients / strokes) into Android vector drawables.

All transforms are baked into the path data (arcs and quads become cubic Beziers first), gradients are turned into
linear / radial fills in viewport coordinates, blur filters are dropped.

Usage: svg2vd.py <raw-dir> <out-dir>
"""
import glob
import math
import os
import re
import sys
import xml.etree.ElementTree as ET

SVG_NS = "{http://www.w3.org/2000/svg}"
NUMBER = re.compile(r"[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?")
NAMED_COLORS = {
    "silver": "#c0c0c0", "gray": "#808080", "grey": "#808080", "navy": "#000080", "black": "#000000", "white": "#ffffff",
    "red": "#ff0000", "green": "#008000", "blue": "#0000ff", "yellow": "#ffff00", "orange": "#ffa500", "purple": "#800080",
    "none": None,
}


def identity():
    return (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)


def multiply(a, b):
    """a * b (apply b first, then a)."""
    return (
        a[0] * b[0] + a[2] * b[1],
        a[1] * b[0] + a[3] * b[1],
        a[0] * b[2] + a[2] * b[3],
        a[1] * b[2] + a[3] * b[3],
        a[0] * b[4] + a[2] * b[5] + a[4],
        a[1] * b[4] + a[3] * b[5] + a[5],
    )


def apply(m, x, y):
    return (m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5])


def parse_transform(text):
    matrix = identity()
    if not text:
        return matrix
    for name, args in re.findall(r"([a-zA-Z]+)\(([^)]*)\)", text):
        values = [float(v) for v in NUMBER.findall(args)]
        if name == "translate":
            step = (1, 0, 0, 1, values[0], values[1] if len(values) > 1 else 0.0)
        elif name == "scale":
            sx = values[0]
            sy = values[1] if len(values) > 1 else sx
            step = (sx, 0, 0, sy, 0, 0)
        elif name == "rotate":
            angle = math.radians(values[0])
            cos, sin = math.cos(angle), math.sin(angle)
            step = (cos, sin, -sin, cos, 0, 0)
            if len(values) == 3:
                px, py = values[1], values[2]
                step = multiply(multiply((1, 0, 0, 1, px, py), step), (1, 0, 0, 1, -px, -py))
        elif name == "matrix":
            step = tuple(values[:6])
        elif name == "skewX":
            step = (1, 0, math.tan(math.radians(values[0])), 1, 0, 0)
        elif name == "skewY":
            step = (1, math.tan(math.radians(values[0])), 0, 1, 0, 0)
        else:
            step = identity()
        matrix = multiply(matrix, step)
    return matrix


class Cursor:
    def __init__(self, text):
        self.text = text
        self.index = 0

    def skip(self):
        while self.index < len(self.text) and self.text[self.index] in " ,\t\r\n":
            self.index += 1

    def at_command(self):
        return self.index >= len(self.text) or self.text[self.index] in "MmLlHhVvCcSsQqTtAaZz"

    def number(self):
        match = NUMBER.match(self.text, self.index)
        if not match:
            raise ValueError(f"number expected at {self.index}: {self.text[self.index:self.index + 20]!r}")
        self.index = match.end()
        return float(match.group(0))

    def flag(self):
        self.skip()
        value = self.text[self.index] == "1"
        self.index += 1
        return value


def tokenize_path(d):
    cursor = Cursor(d)
    while True:
        cursor.skip()
        if cursor.index >= len(d):
            return
        command = d[cursor.index]
        cursor.index += 1
        if command in "Zz":
            yield command, []
            continue
        count = {"H": 1, "V": 1, "M": 2, "L": 2, "T": 2, "S": 4, "Q": 4, "C": 6, "A": 7}[command.upper()]
        numbers = []
        while True:
            cursor.skip()
            if cursor.at_command():
                break
            if command in "Aa":
                def spaced_number():
                    cursor.skip()
                    return cursor.number()

                numbers += [spaced_number(), spaced_number(), spaced_number(), cursor.flag(), cursor.flag(),
                            spaced_number(), spaced_number()]
            else:
                for _ in range(count):
                    cursor.skip()
                    numbers.append(cursor.number())
        yield command, numbers


def arc_to_cubics(x1, y1, rx, ry, rotation, large_arc, sweep, x2, y2):
    if x1 == x2 and y1 == y2:
        return []
    rx, ry = abs(rx), abs(ry)
    if rx == 0 or ry == 0:
        return [("L", x2, y2)]
    phi = math.radians(rotation)
    cos, sin = math.cos(phi), math.sin(phi)
    half_x, half_y = (x1 - x2) / 2, (y1 - y2) / 2
    px = cos * half_x + sin * half_y
    py = -sin * half_x + cos * half_y
    ratio = px * px / (rx * rx) + py * py / (ry * ry)
    if ratio > 1:
        factor = math.sqrt(ratio)
        rx, ry = rx * factor, ry * factor
    numerator = rx * rx * ry * ry - rx * rx * py * py - ry * ry * px * px
    denominator = rx * rx * py * py + ry * ry * px * px
    coefficient = math.sqrt(max(0.0, numerator / denominator)) if denominator else 0.0
    if large_arc == sweep:
        coefficient = -coefficient
    center_x = coefficient * rx * py / ry
    center_y = coefficient * -ry * px / rx
    cx = cos * center_x - sin * center_y + (x1 + x2) / 2
    cy = sin * center_x + cos * center_y + (y1 + y2) / 2

    def angle(ux, uy, vx, vy):
        length = math.sqrt((ux * ux + uy * uy) * (vx * vx + vy * vy))
        if length == 0:
            return 0.0
        value = max(-1.0, min(1.0, (ux * vx + uy * vy) / length))
        result = math.acos(value)
        return -result if ux * vy - uy * vx < 0 else result

    start = angle(1, 0, (px - center_x) / rx, (py - center_y) / ry)
    delta = angle((px - center_x) / rx, (py - center_y) / ry, (-px - center_x) / rx, (-py - center_y) / ry)
    if not sweep and delta > 0:
        delta -= 2 * math.pi
    elif sweep and delta < 0:
        delta += 2 * math.pi

    pieces = max(1, int(math.ceil(abs(delta) / (math.pi / 2))))
    step = delta / pieces
    handle = (4 / 3) * math.tan(step / 4)
    segments = []
    for index in range(pieces):
        first = start + index * step
        second = first + step
        c1, s1, c2, s2 = math.cos(first), math.sin(first), math.cos(second), math.sin(second)
        p1 = (cx + rx * c1 * cos - ry * s1 * sin, cy + rx * c1 * sin + ry * s1 * cos)
        p2 = (cx + rx * c2 * cos - ry * s2 * sin, cy + rx * c2 * sin + ry * s2 * cos)
        d1 = (-rx * s1 * cos - ry * c1 * sin, -rx * s1 * sin + ry * c1 * cos)
        d2 = (-rx * s2 * cos - ry * c2 * sin, -rx * s2 * sin + ry * c2 * cos)
        segments.append(("C", p1[0] + handle * d1[0], p1[1] + handle * d1[1], p2[0] - handle * d2[0], p2[1] - handle * d2[1], p2[0], p2[1]))
    return segments


def path_to_segments(d):
    cx = cy = sx = sy = 0.0
    previous = None
    last_control = None
    segments = []
    for command, values in tokenize_path(d):
        relative = command.islower()
        upper = command.upper()
        if upper == "M":
            for index in range(0, len(values), 2):
                x, y = values[index], values[index + 1]
                if relative:
                    x, y = x + cx, y + cy
                if index == 0:
                    segments.append(("M", x, y))
                    sx, sy = x, y
                else:
                    segments.append(("L", x, y))
                cx, cy = x, y
            last_control = None
        elif upper == "L":
            for index in range(0, len(values), 2):
                x, y = values[index], values[index + 1]
                if relative:
                    x, y = x + cx, y + cy
                segments.append(("L", x, y))
                cx, cy = x, y
            last_control = None
        elif upper == "H":
            for value in values:
                cx = value + (cx if relative else 0.0)
                segments.append(("L", cx, cy))
            last_control = None
        elif upper == "V":
            for value in values:
                cy = value + (cy if relative else 0.0)
                segments.append(("L", cx, cy))
            last_control = None
        elif upper == "C":
            for index in range(0, len(values), 6):
                c1x, c1y, c2x, c2y, x, y = values[index:index + 6]
                if relative:
                    c1x, c1y, c2x, c2y, x, y = c1x + cx, c1y + cy, c2x + cx, c2y + cy, x + cx, y + cy
                segments.append(("C", c1x, c1y, c2x, c2y, x, y))
                last_control = (c2x, c2y)
                cx, cy = x, y
        elif upper in ("S", "Q", "T"):
            for index in range(0, len(values), 4):
                if upper == "S":
                    c2x, c2y, x, y = values[index:index + 4]
                    if relative:
                        c2x, c2y, x, y = c2x + cx, c2y + cy, x + cx, y + cy
                    c1x, c1y = (2 * cx - last_control[0], 2 * cy - last_control[1]) if last_control else (cx, cy)
                    segments.append(("C", c1x, c1y, c2x, c2y, x, y))
                    last_control = (c2x, c2y)
                else:
                    qx, qy, x, y = values[index:index + 4]
                    if relative:
                        qx, qy, x, y = qx + cx, qy + cy, x + cx, y + cy
                    if upper == "T":
                        qx, qy = (2 * cx - last_control[0], 2 * cy - last_control[1]) if last_control else (cx, cy)
                    segments.append(("C", cx + (qx - cx) * 2 / 3, cy + (qy - cy) * 2 / 3, x + (qx - x) * 2 / 3, y + (qy - y) * 2 / 3, x, y))
                    last_control = (qx, qy)
                cx, cy = x, y
        elif upper == "A":
            for index in range(0, len(values), 7):
                rx, ry, rotation, large_arc, sweep, x, y = values[index:index + 7]
                if relative:
                    x, y = x + cx, y + cy
                segments.extend(arc_to_cubics(cx, cy, rx, ry, rotation, large_arc, sweep, x, y))
                last_control = None
                cx, cy = x, y
        elif upper == "Z":
            segments.append(("Z",))
            cx, cy = sx, sy
            last_control = None
        if upper in "CcSsQqTt":
            previous = upper
        else:
            previous = None
    return segments


def transform_segments(segments, matrix):
    result = []
    for segment in segments:
        if segment[0] in ("M", "L"):
            x, y = apply(matrix, segment[1], segment[2])
            result.append((segment[0], x, y))
        elif segment[0] == "C":
            points = [apply(matrix, segment[index], segment[index + 1]) for index in (1, 3, 5)]
            result.append(("C", points[0][0], points[0][1], points[1][0], points[1][1], points[2][0], points[2][1]))
        else:
            result.append(segment)
    return result


def shape_to_segments(tag, attributes):
    get = lambda name, default=0.0: float(attributes.get(name, default))
    if tag in ("circle", "ellipse"):
        cx, cy = get("cx"), get("cy")
        rx, ry = (get("r"), get("r")) if tag == "circle" else (get("rx"), get("ry"))
        point = lambda x, y: f"M{cx} {cy}A{rx} {ry} 0 1 1 {x} {y}A{rx} {ry} 0 1 1 {cx} {cy}Z"
        return path_to_segments(point(cx - rx, cy))
    if tag == "rect":
        x, y, w, h = get("x"), get("y"), get("width"), get("height")
        rx, ry = get("rx", get("ry")), get("ry", get("rx"))
        rx, ry = min(rx, w / 2), min(ry, h / 2)
        text = (f"M{x + rx} {y}H{x + w - rx}A{rx} {ry} 0 0 1 {x + w} {y + ry}V{y + h - ry}"
                f"A{rx} {ry} 0 0 1 {x + w - rx} {y + h}H{x + rx}A{rx} {ry} 0 0 1 {x} {y + h - ry}"
                f"V{y + ry}A{rx} {ry} 0 0 1 {x + rx} {y}Z")
        return path_to_segments(text)
    if tag in ("polygon", "polyline"):
        values = [float(v) for v in NUMBER.findall(attributes.get("points", ""))]
        segments = []
        for index in range(0, len(values) - 1, 2):
            segments.append(("M" if index == 0 else "L", values[index], values[index + 1]))
        if tag == "polygon":
            segments.append(("Z",))
        return segments
    if tag == "line":
        return [("M", get("x1"), get("y1")), ("L", get("x2"), get("y2"))]
    return []


def bounds(segments):
    xs = [segment[index] for segment in segments for index in range(1, len(segment) - (1 if segment[0] == "C" else 0), 2)]
    ys = [segment[index] for segment in segments for index in range(2, len(segment) - (1 if segment[0] == "C" else 0), 2)]
    if not xs:
        return None
    return min(xs), min(ys), max(xs), max(ys)


def serialize(segments):
    def fmt(value):
        text = f"{value:.3f}".rstrip("0").rstrip(".")
        return "0" if text in ("-0", "") else text

    parts = []
    for segment in segments:
        if segment[0] == "Z":
            parts.append("Z")
        elif segment[0] in ("M", "L"):
            parts.append(segment[0] + fmt(segment[1]) + " " + fmt(segment[2]))
        else:
            parts.append("C" + " ".join(fmt(v) for v in segment[1:]))
    return " ".join(parts)


def parse_color(text, fallback="#000000", opacity=1.0):
    if not text:
        text = fallback
    text = text.strip()
    if text in NAMED_COLORS:
        text = NAMED_COLORS[text] or fallback
    if text.startswith("url("):
        return None
    if not text.startswith("#"):
        return fallback
    digits = text[1:]
    if len(digits) == 3:
        digits = "".join(ch * 2 for ch in digits)
    if len(digits) == 8:
        alpha = int(digits[0:2], 16) / 255.0
        digits = digits[2:]
    else:
        alpha = 1.0
    return (digits.upper(), alpha * opacity)


def argb(rgb, alpha):
    return "#" + f"{max(0, min(255, int(round(alpha * 255)))):02X}" + rgb


def mix(first, second, t):
    channels = [int(first[index:index + 2], 16) for index in (0, 2, 4)]
    other = [int(second[index:index + 2], 16) for index in (0, 2, 4)]
    return "".join(f"{int(round(a + (b - a) * t)):02X}" for a, b in zip(channels, other))


def collect_gradients(root):
    gradients = {}
    for element in root.iter():
        if element.tag in (SVG_NS + "linearGradient", SVG_NS + "radialGradient"):
            attributes = {k: v for k, v in element.attrib.items()}
            stops = [(float(s.get("offset", "0").rstrip("%")) / (100.0 if s.get("offset", "").endswith("%") else 1.0),
                      parse_color(s.get("stop-color"), "#000000", float(s.get("stop-opacity", "1"))))
                     for s in element if s.tag == SVG_NS + "stop"]
            gradients[element.get("id")] = {"type": element.tag[len(SVG_NS):], "attributes": attributes, "stops": stops}
    for key, gradient in gradients.items():
        link = gradient["attributes"].get("href") or gradient["attributes"].get(SVG_NS + "href")
        seen = set()
        while link and link.lstrip("#") in gradients and link not in seen:
            seen.add(link)
            parent = gradients[link.lstrip("#")]
            for name, value in parent["attributes"].items():
                gradient["attributes"].setdefault(name, value)
            if not gradient["stops"]:
                gradient["stops"] = parent["stops"]
            link = parent["attributes"].get("href")
    return gradients


def gradient_xml(gradient, box, matrix):
    attributes = gradient["attributes"]
    stops = sorted(gradient["stops"], key=lambda s: s[0])
    if not stops or box is None:
        return None
    user_space = attributes.get("gradientUnits") == "userSpaceOnUse"
    transform = multiply(matrix, parse_transform(attributes.get("gradientTransform")))
    bx, by, bw, bh = box
    bw, bh = max(bw, 1e-6), max(bh, 1e-6)

    def point(x, y):
        if not user_space:
            x, y = bx + x * bw, by + y * bh
        return apply(transform, x, y)

    def color_at(offset):
        if offset <= stops[0][0]:
            return stops[0][1]
        if offset >= stops[-1][0]:
            return stops[-1][1]
        for (o1, (c1, a1)), (o2, (c2, a2)) in zip(stops, stops[1:]):
            if o1 <= offset <= o2:
                t = (offset - o1) / (o2 - o1) if o2 > o1 else 0.0
                return mix(c1, c2, t), a1 + (a2 - a1) * t
        return stops[-1][1]

    start = color_at(0.0)
    end = color_at(1.0)
    middle = color_at(0.5)
    alpha = min(start[1], middle[1], end[1])
    colors = (f'android:startColor="{argb(start[0], start[1])}" '
              f'android:centerColor="{argb(middle[0], middle[1])}" android:endColor="{argb(end[0], end[1])}"')
    if len(stops) == 2 and abs(stops[0][0]) < 1e-6 and abs(stops[1][0] - 1) < 1e-6:
        colors = f'android:startColor="{argb(start[0], start[1])}" android:endColor="{argb(end[0], end[1])}"'

    if gradient["type"] == "linearGradient":
        sx, sy = point(float(attributes.get("x1", "0")), float(attributes.get("y1", "0")))
        ex, ey = point(float(attributes.get("x2", "1")), float(attributes.get("y2", "0")))
        if abs(sx - ex) < 1e-3 and abs(sy - ey) < 1e-3:
            return None
        coords = (f'android:startX="{sx:.3f}" android:startY="{sy:.3f}" android:endX="{ex:.3f}" android:endY="{ey:.3f}"')
        kind = "linear"
    else:
        cx, cy = point(float(attributes.get("cx", "0.5")), float(attributes.get("cy", "0.5")))
        radius = float(attributes.get("r", "0.5"))
        edge_x = point(float(attributes.get("cx", "0.5")) + radius, float(attributes.get("cy", "0.5")))
        edge_y = point(float(attributes.get("cx", "0.5")), float(attributes.get("cy", "0.5")) + radius)
        reach = (math.hypot(edge_x[0] - cx, edge_x[1] - cy) + math.hypot(edge_y[0] - cx, edge_y[1] - cy)) / 2
        if reach < 1e-3:
            return None
        coords = f'android:centerX="{cx:.3f}" android:centerY="{cy:.3f}" android:gradientRadius="{reach:.3f}"'
        kind = "radial"
    return (f'<gradient xmlns:android="http://schemas.android.com/apk/res/android" android:type="{kind}" {coords} {colors} '
            f'android:tileMode="clamp"/>', argb(start[0], alpha))


def convert(svg_text, size_dp=16.0):
    root = ET.fromstring(svg_text)
    gradients = collect_gradients(root)
    view_box = [float(v) for v in root.get("viewBox", "0 0 32 32").split()]
    scale_x = 32.0 / (view_box[2] - view_box[0])
    scale_y = 32.0 / (view_box[3] - view_box[1])
    viewport = multiply((scale_x, 0, 0, scale_y, -view_box[0] * scale_x, -view_box[1] * scale_y), identity())
    paths = []

    def walk(element, matrix, style, opacity):
        for child in element:
            if child.tag == SVG_NS + "defs":
                continue
            tag = child.tag[len(SVG_NS):] if child.tag.startswith(SVG_NS) else child.tag
            if tag not in ("g", "path", "circle", "ellipse", "rect", "polygon", "polyline", "line"):
                continue
            local = multiply(matrix, parse_transform(child.get("transform")))
            inherited = dict(style)
            for name in ("fill", "stroke", "stroke-width", "fill-rule", "fill-opacity", "stroke-opacity"):
                if child.get(name) is not None:
                    inherited[name] = child.get(name)
            local_opacity = opacity * float(child.get("opacity", "1"))
            if tag == "g":
                walk(child, local, inherited, local_opacity)
                continue
            segments = path_to_segments(child.get("d")) if tag == "path" else shape_to_segments(tag, child.attrib)
            segments = transform_segments(segments, local)
            if not segments:
                continue
            box = bounds(segments)
            data = f'android:pathData="{serialize(segments)}"'
            fill_opacity = float(inherited.get("fill-opacity", "1")) * local_opacity
            fill_parsed = parse_color(inherited.get("fill", "#000000"), "#000000", fill_opacity)
            stroke_opacity = float(inherited.get("stroke-opacity", "1")) * local_opacity
            stroke_parsed = parse_color(inherited.get("stroke"), None, stroke_opacity) \
                if inherited.get("stroke") and inherited["stroke"] != "none" else None
            fill = inherited.get("fill", "#000000")
            gradient = re.match(r"url\(#([^)]+)\)", fill or "")
            if fill == "none":
                fill_parsed = None
            paint = None
            if gradient and gradient.group(1) in gradients:
                paint = gradient_xml(gradients[gradient.group(1)], box, local)
            if paint is None and stroke_parsed is None and fill_parsed is None:
                continue
            stroke_scale = math.sqrt(abs(local[0] * local[3] - local[1] * local[2]))
            stroke_width = float(inherited.get("stroke-width", "1")) * stroke_scale
            if inherited.get("fill-rule") == "evenodd":
                data += ' android:fillType="evenOdd"'
            if paint is None and fill_parsed is not None:
                data += f' android:fillColor="{argb(fill_parsed[0], fill_parsed[1])}"'
            if paint is not None and fill_opacity < 0.999:
                data += f' android:fillAlpha="{fill_opacity:.3f}"'
            if stroke_parsed is not None:
                data += (f' android:strokeColor="{argb(stroke_parsed[0], stroke_parsed[1])}" android:strokeWidth="{stroke_width:.3f}"'
                         ' android:strokeLineCap="round" android:strokeLineJoin="round"')
            if paint is not None:
                line = (data + ">\n            <aapt:attr name=\"android:fillColor\">\n                " + paint[0]
                        + "\n            </aapt:attr>\n        </path>")
            else:
                line = data + "/>"
            paths.append(line)

    walk(root, viewport, {"fill": "#000000"}, 1.0)
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    xmlns:aapt="http://schemas.android.com/aapt"\n'
            f'    android:width="{size_dp:g}dp" android:height="{size_dp:g}dp"\n'
            f'    android:viewportWidth="32" android:viewportHeight="32">\n'
            + "".join(f"        <path {line}\n" for line in paths)
            + "</vector>\n")


def main():
    raw_dir, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    failed = []
    for name in sorted(glob.glob(os.path.join(raw_dir, "*.svg"))):
        base = os.path.basename(name)[:-4]
        try:
            text = convert(open(name, encoding="utf-8").read())
        except Exception as error:  # noqa: BLE001
            failed.append((base, repr(error)))
            continue
        with open(os.path.join(out_dir, f"ic_{base}.xml"), "w", encoding="utf-8") as handle:
            handle.write(text)
    print("converted", len(glob.glob(os.path.join(out_dir, "*.xml"))), "failed", failed)


if __name__ == "__main__":
    main()
