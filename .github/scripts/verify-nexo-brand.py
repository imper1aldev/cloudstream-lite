"""Check the shared Android identity with `python .github/scripts/verify-nexo-brand.py`."""

import struct
from pathlib import Path
from xml.etree import ElementTree


def png_size(path):
    with path.open("rb") as png:
        header = png.read(24)
    assert header[:8] == b"\x89PNG\r\n\x1a\n" and header[12:16] == b"IHDR", path
    return struct.unpack(">II", header[16:24])


def main():
    sources = Path(__file__).resolve().parents[2] / "app/src"
    main_source = sources / "main"
    res = main_source / "res"
    android = "{http://schemas.android.com/apk/res/android}"
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

    app = ElementTree.parse(main_source / "AndroidManifest.xml").find("application")
    assert app is not None
    assert app.attrib[android + "banner"] == "@mipmap/ic_banner"
    banner = res / "mipmap-xhdpi/ic_banner.png"
    assert set(sources.glob("*/res/mipmap-*/ic_banner.*")) == {banner}
    assert png_size(banner) == (320, 180)

    icon_names = {"icon": "ic_launcher", "roundIcon": "ic_launcher_round"}
    for attribute, name in icon_names.items():
        assert app.attrib[android + attribute] == f"@mipmap/{name}"
        adaptive = res / f"mipmap-anydpi-v26/{name}.xml"
        expected = {adaptive}
        for density, side in densities.items():
            fallback = res / f"mipmap-{density}/{name}.png"
            assert png_size(fallback) == (side, side), fallback
            expected.add(fallback)
        assert set(sources.glob(f"*/res/mipmap-*/{name}.*")) == expected
        layers = ElementTree.parse(adaptive).getroot()
        assert layers.tag == "adaptive-icon"
        assert {layer.tag: layer.attrib[android + "drawable"] for layer in layers} == {
            "background": "@color/nexo_launcher_background",
            "foreground": "@drawable/ic_nexo_foreground",
            "monochrome": "@drawable/ic_nexo_monochrome",
        }

    foreground = ElementTree.parse(res / "drawable/ic_nexo_foreground.xml").find("path")
    monochrome = ElementTree.parse(res / "drawable/ic_nexo_monochrome.xml").find("path")
    assert foreground is not None and monochrome is not None
    assert foreground.attrib[android + "fillColor"] == "#7C83FF"
    assert monochrome.attrib[android + "fillColor"] == "#FFFFFF"
    assert foreground.attrib[android + "pathData"] == monochrome.attrib[android + "pathData"]
    splash = ElementTree.parse(res / "drawable/splash_background.xml").getroot()
    assert {layer.attrib[android + "drawable"] for layer in splash} == {
        "@color/nexo_launcher_background", "@drawable/ic_nexo_foreground",
    }
    brand = ElementTree.parse(res / "values/nexo_brand.xml")
    assert brand.findtext("color[@name='nexo_launcher_background']") == "#0B0D14"
    styles = ElementTree.parse(res / "values/styles.xml")
    app_theme = styles.find("style[@name='AppTheme']")
    assert app_theme is not None
    assert app_theme.findtext("item[@name='android:windowSplashScreenBackground']") == "@color/nexo_launcher_background"
    assert app_theme.findtext("item[@name='android:windowSplashScreenAnimatedIcon']") == "@drawable/ic_nexo_foreground"

    notification = ElementTree.parse(res / "drawable/ic_nexo_notification_cloud.xml").find("path")
    assert notification is not None and notification.attrib[android + "fillColor"] == "#FFFFFF"
    services = main_source / "java/com/lagradost/cloudstream3/services"
    for worker in ("BackupWorkManager", "SubscriptionWorkManager"):
        assert ".setSmallIcon(R.drawable.ic_nexo_notification_cloud)" in (services / f"{worker}.kt").read_text(encoding="utf-8")

    distribution_art = main_source / "ic_launcher-playstore.png"
    assert png_size(distribution_art) == (512, 512)
    for source_set in ("debug", "prerelease"):
        variant_art = sources / source_set / distribution_art.name
        assert variant_art.read_bytes() == distribution_art.read_bytes(), variant_art
    print("Verified shared NexoStream launcher, TV banner, splash and distribution art.")


if __name__ == "__main__":
    main()
