#!/usr/bin/env python3
"""Verify provider packaging and keep document parsers out of the server JVM."""
import argparse
import pathlib
import zipfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("jar", type=pathlib.Path)
parser.add_argument("--experimental", action="store_true")
args = parser.parse_args()
service = "META-INF/services/dk.dc.riddler.spi.processing.ProcessorProvider"
with zipfile.ZipFile(args.jar) as jar:
    names = set(jar.namelist())
    providers = set()
    if service in names:
        providers = {line.split("#", 1)[0].strip()
                     for line in jar.read(service).decode("utf-8").splitlines()}
        providers.discard("")
    expected = {
        "dk.dc.riddler.processing.tika.TikaProcessorProvider",
        "dk.dc.riddler.processing.tika.PodmanTikaProcessorProvider",
        "dk.dc.riddler.processing.clamav.ClamavProcessorProvider",
    }
    if args.experimental:
        if not expected.issubset(providers):
            raise SystemExit(f"Missing experimental providers: {expected - providers}")
        for provider in expected:
            if provider.replace(".", "/") + ".class" not in names:
                raise SystemExit(f"Provider class missing: {provider}")
    elif expected.intersection(providers):
        raise SystemExit("Experimental providers leaked into default distribution")
    forbidden = ("org/apache/pdfbox/", "org/apache/poi/",
                 "dk/dc/riddler/parser/runtime/")
    if any(name.startswith(forbidden) for name in names):
        raise SystemExit("Document parser implementation leaked into server JVM")
print("Distribution boundary verified")
