"""Compare official audio metadata with manually supplied NexoStream observations."""

import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener


COUNTRIES = ("mx", "es")
LABELS = ("LAT", "CAST", "ENG", "ES-SIN-REGIÓN", "DESCONOCIDO", "OTRO")
# The locale region describes the audio, independently of the catalog country.
LAT_REGIONS = frozenset("419 ARG BOL CHL COL CRI CUB DOM ECU SLV GTM HND MEX NIC PAN PRY PER PRI URY VEN".split())


@dataclass(frozen=True)
class Case:
    category: str
    title: str
    imdb_id: str
    episode_title: str | None = None  # All selected television episodes are S1E1.

    @property
    def identity(self):
        return self.imdb_id + ("/S1E1" if self.episode_title else "")


CASES = (
    Case("Película", "Titanic", "tt0120338"),
    Case("Película", "The Dark Knight", "tt0468569"),
    Case("Película", "Coco", "tt2380307"),
    Case("Serie", "Chernobyl", "tt7366338", "1:23:45"),
    Case("Serie", "The Queen's Gambit", "tt10048342", "Openings"),
    Case("Serie", "Breaking Bad", "tt0903747", "Pilot"),
    Case("Anime", "Death Note", "tt0877057", "Rebirth"),
    Case("Anime", "Fullmetal Alchemist: Brotherhood", "tt1355642", "Fullmetal Alchemist"),
    Case("Anime", "One-Punch Man", "tt4508902", "The Strongest Man"),
    Case("Dorama", "Squid Game", "tt10919420", "Red Light, Green Light"),
    Case("Dorama", "Crash Landing on You", "tt10850932", "Episode 1"),
    Case("Dorama", "Extraordinary Attorney Woo", "tt20869502", "Extraordinary Attorney Woo"),
)


class NoRedirects(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def fetch_show(opener, imdb_id, key):
    request = Request(
        f"https://api.movieofthenight.com/v4/shows/{imdb_id}?output_language=en&series_granularity=episode",
        headers={"X-API-Key": key, "Accept": "application/json"},
    )
    try:
        with opener.open(request, timeout=12) as response:
            return json.load(response), None, False
    except HTTPError as error:
        return None, f"HTTP {error.code}", error.code in (401, 403, 429)
    except (URLError, OSError):
        return None, "Error de conexión", False
    except ValueError:
        return None, "Respuesta JSON inválida", False


def objects(items):
    return [item for item in items if isinstance(item, dict)] if isinstance(items, list) else []


def exact_title(value):
    return " ".join(value.casefold().split()) if isinstance(value, str) else ""


def match_item(case, show):
    kind = "series" if case.episode_title else "movie"
    if not isinstance(show, dict) or show.get("imdbId") != case.imdb_id or show.get("showType") != kind:
        return None, "Identidad de la obra sin verificar"
    if not case.episode_title:
        return show, None

    # OpenAPI v4 does not define numbers on these objects. The verified exact title
    # must identify a unique episode across all seasons, even when the arrays are reordered.
    candidates = [
        (season, episode)
        for season in objects(show.get("seasons"))
        for episode in objects(season.get("episodes"))
        if exact_title(episode.get("title")) == exact_title(case.episode_title)
    ]
    if len(candidates) != 1:
        return None, "Episodio sin verificar" if not candidates else "Título de episodio ambiguo"
    season, episode = candidates[0]
    if any(item.get("number") not in (None, 1, "1") for item in (season, episode)):
        return None, "Numeración de episodio incompatible"
    return episode, None


def audio_label(locale):
    if not isinstance(locale, dict):
        return "DESCONOCIDO"
    language = str(locale.get("language") or "").lower()
    region = str(locale.get("region") or "").upper()
    if language in ("en", "eng"):
        return "ENG"
    if language in ("es", "spa"):
        if region in LAT_REGIONS or region == "MX":
            return "LAT"
        if region in ("ES", "ESP"):
            return "CAST"
        return "DESCONOCIDO" if region else "ES-SIN-REGIÓN"
    if language in ("und", "mul", "zxx") or not re.fullmatch(r"[a-z]{2,3}", language):
        return "DESCONOCIDO"
    return "OTRO"


def metadata(item, country):
    options_map = item.get("streamingOptions")
    if not isinstance(options_map, dict):
        return None, "Metadatos sin opciones"
    options = objects(options_map.get(country))
    if not options:
        return None, "Sin oferta informada"
    audio_lists = [option.get("audios") for option in options]
    labels = {audio_label(locale) for tracks in audio_lists if isinstance(tracks, list) for locale in tracks}
    if not labels:
        return None, "Oferta sin audio informado"
    if any(not isinstance(tracks, list) or not tracks for tracks in audio_lists):
        labels.add("DESCONOCIDO")
    return labels, render_labels(labels)


def render_labels(labels):
    return ", ".join(label for label in LABELS if label in labels) or "Sin pistas observadas"


def load_evidence(path):
    if not path:
        return {}
    evidence = json.loads(path.read_text(encoding="utf-8"))
    identities = {case.identity for case in CASES}
    if not isinstance(evidence, dict) or set(evidence) - identities:
        raise ValueError("La evidencia debe usar una de las identidades de la tabla.")
    for countries in evidence.values():
        if not isinstance(countries, dict) or set(countries) - set(COUNTRIES):
            raise ValueError("La evidencia debe indicar el país mx o es.")
        for entry in countries.values():
            if not isinstance(entry, dict) or entry.get("method") not in ("reproduccion", "etiqueta"):
                raise ValueError("El método de la observación debe ser reproduccion o etiqueta.")
            labels = entry.get("tracks")
            if not isinstance(labels, list) or any(not isinstance(label, str) or label not in LABELS for label in labels):
                raise ValueError("La observación debe listar pistas con las etiquetas del piloto.")
    return evidence


def compare(audio_metadata, evidence):
    results = []
    for country in COUNTRIES:
        entry = evidence.get(country)
        if entry is None:
            continue
        labels = set(entry["tracks"])
        observed = f"{country.upper()} {entry['method']}: {render_labels(labels)}"
        expected = audio_metadata.get(country)
        if expected is not None:
            names = {"LAT", "CAST", "ENG"}
            only_api = (expected - labels) & names
            only_nexo = (labels - expected) & names
            differences = []
            if only_api:
                differences.append(f"solo en metadatos: {render_labels(only_api)}")
            if only_nexo:
                differences.append(f"solo observado en Nexo: {render_labels(only_nexo)}")
            if differences:
                observed += " / " + " / ".join(differences)
            elif expected & labels & names:
                observed += " / coinciden las etiquetas LAT/CAST/ENG informadas"
            else:
                observed += " / sin etiquetas LAT/CAST/ENG comparables"
        else:
            observed += " / catálogo no comparable"
        results.append(observed)
    return "<br>".join(results) or "Sin evidencia Nexo"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixture", type=Path, help="Respuestas artificiales por IMDb. Sin acceso a red.")
    parser.add_argument("--nexo-evidence", type=Path, help="JSON local de observaciones por identidad y país.")
    args = parser.parse_args()

    try:
        fixture = json.loads(args.fixture.read_text(encoding="utf-8")) if args.fixture else None
        if args.fixture and not isinstance(fixture, dict):
            raise ValueError("El fixture debe ser un objeto JSON con claves IMDb.")
        evidence = load_evidence(args.nexo_evidence)
    except (ValueError, OSError):
        parser.error("No se pudo leer el JSON local o su esquema no es válido. Consulta la nota del piloto.")

    key = os.environ.get("MOVIE_OF_THE_NIGHT_API_KEY", "").strip()
    opener = build_opener(NoRedirects())
    mode = "fixture artificial" if fixture is not None else "API en vivo" if key else "sin clave API"
    print(f"Modo: {mode}.")
    print("\n| Grupo | Caso | IMDb | MX | ES | Observación Nexo |")
    print("|---|---|---|---|---|---|")
    blocked = None
    identified = 0
    reported = 0
    for case in CASES:
        if fixture is not None:
            show, error = fixture.get(case.imdb_id), None if case.imdb_id in fixture else "Sin muestra artificial"
        elif not key or blocked:
            show, error = None, blocked or "Pendiente (sin clave)"
        else:
            show, error, stop = fetch_show(opener, case.imdb_id, key)
            if stop:
                blocked = f"Omitido tras {error}"

        item, error = (None, error) if error else match_item(case, show)
        audio_metadata = {}
        descriptions = []
        if item is not None:
            identified += 1
        for country in COUNTRIES:
            labels, description = metadata(item, country) if item is not None else (None, error)
            audio_metadata[country] = labels
            descriptions.append(description)
            if labels is not None:
                reported += 1
        name = f"{case.title} S1E1 — {case.episode_title}" if case.episode_title else case.title
        comparison = compare(audio_metadata, evidence.get(case.identity, {}))
        print(f"| {case.category} | {name} | {case.imdb_id} | {' | '.join(descriptions)} | {comparison} |")

    print(f"\nIdentidades verificadas en este modo: {identified}/{len(CASES)}. Países con pistas informadas: {reported}/{len(CASES) * len(COUNTRIES)}.")
    if fixture is not None or reported == 0:
        print("Cobertura real no medible con esta ejecución.")
    print("Fuente de catálogo: Streaming Availability API by Movie of the Night (https://www.movieofthenight.com/about/api).")


if __name__ == "__main__":
    main()
