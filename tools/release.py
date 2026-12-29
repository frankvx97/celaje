#!/usr/bin/env python3
"""Decide la versión que toca publicar y redacta sus novedades.

Si la versión de gradle.properties aún no se publica, se usa esa; si no, la siguiente a la
última etiqueta (0.5.0, 0.5.1, 0.5.2…). Las novedades son los títulos de las PR fusionadas desde
entonces, uno por línea con «- »: la app los muestra tal cual.

Uso:  python3 tools/release.py novedades.md   # escribe las novedades e imprime la versión
"""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout.strip()


def numbers(version):
    m = re.fullmatch(r"v?(\d+)\.(\d{1,3})\.(\d{1,3})", version.strip())
    return tuple(map(int, m.groups())) if m else None


def next_version(base, tags):
    """La versión base o, si ya se alcanzó, la siguiente a la última publicada."""
    published = [n for n in map(numbers, tags) if n]
    if not published or numbers(base) > max(published):
        return numbers(base)
    major, minor, patch = max(published)
    if patch == 999:  # versionCode reserva tres cifras para cada parte.
        sys.exit("Sube contraluz.version en gradle.properties")
    return major, minor, patch + 1


def title(subject, body):
    """El título de la PR en una fusión, o el asunto de un commit suelto."""
    if subject.startswith("Merge pull request"):
        return next((line.strip() for line in body.splitlines() if line.strip()), None)
    if subject.startswith("Merge "):
        return None
    return re.sub(r"\s*\(#\d+\)$", "", subject)


def main():
    tags = git("tag", "--list", "v*").split()
    base = re.search(r"^contraluz\.version=(.+)$", (ROOT / "gradle.properties").read_text(), re.M)[1]
    since = max((t for t in tags if numbers(t)), key=numbers, default=None)
    if since:
        if git("rev-parse", since + "^{commit}") == git("rev-parse", "HEAD"):
            sys.exit(f"Este commit ya se publicó como {since}")
        if subprocess.run(["git", "merge-base", "--is-ancestor", since, "HEAD"], cwd=ROOT).returncode:
            sys.exit(f"{since} es más reciente que este commit: publicarlo sería retroceder")
    log = git("log", "--first-parent", "--format=%s%x1f%b%x1e", *([f"{since}..HEAD"] if since else []))
    news = []
    for entry in filter(None, (e.strip("\n") for e in log.split("\x1e"))):
        subject, _, body = entry.partition("\x1f")
        # En la primera publicación solo cuentan las PR, no los commits con los que nació el repositorio.
        if not since and not subject.startswith("Merge pull request") and not re.search(r"\(#\d+\)$", subject):
            continue
        t = title(subject, body)
        if t and t not in news:
            news.append(t)
    version = ".".join(map(str, next_version(base, tags)))
    text = "## Novedades\n\n" + "\n".join(f"- {t}" for t in news or ["Mejoras internas"])
    text += "\n\n## Instalar\n\nDescarga `contraluz.apk` y ábrelo en tu teléfono. Si ya tienes la app, se actualiza y conserva tus ediciones.\n\nEn un iPhone, `contraluz.ipa` se instala con tu cuenta gratuita de Apple: [cómo hacerlo](https://github.com/frankvx97/contraluz-app/blob/main/README.es.md#en-un-iphone).\n"
    pathlib.Path(sys.argv[1]).write_text(text)
    print(version)


if __name__ == "__main__":
    main()
