# Piloto de doblaje de NexoStream 0.4.0

El piloto contiene 12 casos, tres por grupo. Para series, anime y doramas evalúa S1E1. La muestra no permite extrapolar a temporadas completas ni a otros títulos.

| Grupo | Casos | MX | ES | Evidencia Nexo |
|---|---|---|---|---|
| Películas | 3 | Pendiente | Pendiente | Sin aportar |
| Series | 3 | Pendiente | Pendiente | Sin aportar |
| Anime | 3 | Pendiente | Pendiente | Sin aportar |
| Doramas | 3 | Pendiente | Pendiente | Sin aportar |

La ejecución sin `MOVIE_OF_THE_NIGHT_API_KEY` devuelve las 12 filas por título y cero consultas. **La cobertura real de doblaje sigue sin medirse.** El fixture artificial prueba la clasificación, un episodio fuera de orden, un título duplicado y la ausencia de pistas. Sus resultados no describen los catálogos actuales.

## Ejecutar

El script requiere Python 3.10 o posterior.

```powershell
python -X utf8 docs/diagnostics/nexo-dub-pilot.py
python -X utf8 docs/diagnostics/nexo-dub-pilot.py --fixture docs/diagnostics/nexo-dub-pilot-fixture.json
```

Con una clave de la plataforma de desarrolladores en `MOVIE_OF_THE_NIGHT_API_KEY`, la primera orden consulta el endpoint v4 oficial una vez por IMDb y lee los catálogos `mx` y `es` de la respuesta. La clave viaja en el encabezado `X-API-Key`. La salida omite ese encabezado. [Contrato OpenAPI](https://github.com/movieofthenight/streaming-availability-api/blob/main/openapi.yaml)

La identificación de episodio exige el IMDb correcto y un único título exacto en toda la serie, con normalización de espacios y mayúsculas. La posición en los arreglos no identifica temporada ni episodio. Un episodio ausente, ambiguo o con numeración incompatible queda pendiente. Solo se leen las pistas del elemento identificado. [OpenAPI de Movie of the Night](https://github.com/movieofthenight/streaming-availability-api/blob/main/openapi.yaml)

`LAT` es audio español con región latinoamericana explícita, como `MEX` o `419`. `CAST` es audio español con región `ESP`, `ENG` es inglés y `ES-SIN-REGIÓN` es audio español sin región. `DESCONOCIDO` marca una etiqueta insuficiente o inválida. `OTRO` señala otro idioma. MX y ES identifican el país del catálogo. Las pistas se agregan entre las ofertas de ese país. Cada oferta puede tener una combinación distinta. [Esquema `locale` y `streamingOption`](https://github.com/movieofthenight/streaming-availability-api/blob/main/openapi.yaml)

Para comparar con observaciones de Nexo, añade `--nexo-evidence ruta-local.json`. Selecciona el mismo IMDb, episodio y país, e indica `reproduccion` para una pista comprobada o `etiqueta` si solo se vio su nombre. Este ejemplo usa datos artificiales.

```json
{
  "tt0120338": {"mx": {"method": "reproduccion", "tracks": ["LAT", "ENG"]}},
  "tt10919420/S1E1": {"es": {"method": "etiqueta", "tracks": ["CAST"]}}
}
```

La comparación señala coincidencias y diferencias en las etiquetas LAT, CAST y ENG. Los catálogos de Movie of the Night aportan metadatos de sus propios servicios. Las observaciones de Nexo describen únicamente los enlaces revisados.

`NexoDubPilotTest#observesProviderAudioLabels` genera observaciones de tipo `etiqueta` en HPE. Recibe `nexoPilotCases` con entradas `IMDb:TMDB:movie` o `IMDb:TMDB:tv` separadas por comas y lee `nexo-dub-pilot.cs3` desde la caché de la APK de pruebas. Registra la identidad verificada, el estado de la extracción y los códigos de audio. Las observaciones de este dispositivo solo se asignan a MX o ES cuando se conoce la región desde la que se hizo la consulta.

Los catálogos de los distribuidores permiten verificar el nombre de los episodios. [Chernobyl](https://www.hbomax.com/tv/en/show/396999a6-3fff-4af3-802b-10c46d10deff/s1/e1-12345/21acd328-6298-4928-bb08-e926d776f63d) · [The Queen's Gambit](https://www.netflix.com/title/80234304) · [Breaking Bad](https://www.amc.com/blogs/aaron-paul-shares-five-of-his-favorite-jesse-pinkman-scenes-from-breaking-bad--1004397) · [Death Note](https://www.netflix.com/mo-en/title/70204970) · [Fullmetal Alchemist: Brotherhood](https://www.crunchyroll.com/watch/GE00007426TEIN/fullmetal-alchemist) · [One-Punch Man](https://www.crunchyroll.com/watch/GY5PDJGDY/the-strongest-man) · [Squid Game](https://www.netflix.com/title/81040344) · [Crash Landing on You](https://www.netflix.com/cx/title/81159258) · [Extraordinary Attorney Woo](https://www.netflix.com/aw/title/81518991)
