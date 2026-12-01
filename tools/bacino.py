"""Ricava il perimetro del bacino del torrente Erro dal modello digitale del terreno.

Usa il DEM Copernicus GLO-30 (30 m, gratuito) e pysheds: calcola le direzioni di
deflusso, aggancia il punto di chiusura sull'Erro e delimita tutto ciò che drena lì.
Scrive il GeoJSON (WGS84) per l'app e controlla che il risultato sia sensato.

Uso: python tools/bacino.py [--lat 44.645 --lon 8.4265] [--out android/app/src/main/assets/bacino_erro.geojson]
"""

import argparse
import json
import math
import sys
import urllib.request
from pathlib import Path

import numpy as np
from pysheds.grid import Grid
from shapely.geometry import Point, shape, mapping
from shapely.ops import unary_union

TILE = "Copernicus_DSM_COG_10_N44_00_E008_00_DEM"
URL = f"https://copernicus-dem-30m.s3.amazonaws.com/{TILE}/{TILE}.tif"

# Punti di controllo: devono stare dentro (o fuori) dal bacino
DENTRO = {"Cartosio Erro": (8.42111, 44.57333), "Sassello": (8.48572, 44.48233)}
FUORI = {"Mombaldone Bormida": (8.335, 44.56889), "Piampaludo (Orba)": (8.58092, 44.4623)}


def area_km2(geom):
    lat0 = math.radians(geom.centroid.y)
    kx, ky = 111.32 * math.cos(lat0), 110.57
    from shapely.affinity import scale
    return scale(geom, xfact=kx, yfact=ky, origin=(0, 0)).area


def main():
    ap = argparse.ArgumentParser()
    # Chiusura predefinita: l'Erro all'altezza di Melazzo, poco prima della confluenza in Bormida
    ap.add_argument("--lat", type=float, default=44.6450)
    ap.add_argument("--lon", type=float, default=8.4265)
    ap.add_argument("--out", default="android/app/src/main/assets/bacino_erro.geojson")
    args = ap.parse_args()

    dem_path = Path("dem.tif")
    if not dem_path.exists():
        print("Scarico il DEM Copernicus...")
        urllib.request.urlretrieve(URL, dem_path)

    grid = Grid.from_raster(str(dem_path))
    dem = grid.read_raster(str(dem_path))
    print("Correggo le depressioni e calcolo i deflussi...")
    dem = grid.fill_depressions(grid.fill_pits(dem))
    dem = grid.resolve_flats(dem)
    fdir = grid.flowdir(dem)
    acc = grid.accumulation(fdir)

    # Aggancio al corso d'acqua principale più vicino (oltre ~70 km² drenati)
    x, y = grid.snap_to_mask(acc > 100_000, (args.lon, args.lat))
    print(f"Punto di chiusura agganciato a lon {x:.5f}, lat {y:.5f}")
    catch = grid.catchment(x=x, y=y, fdir=fdir, xytype="coordinate")
    grid.clip_to(catch)
    vista = grid.view(catch, dtype=np.uint8)

    poligoni = [shape(g) for g, v in grid.polygonize(vista) if v == 1]
    bacino = unary_union(poligoni)
    if bacino.geom_type == "MultiPolygon":
        bacino = max(bacino.geoms, key=lambda g: g.area)
    bacino = bacino.buffer(0).simplify(0.0004, preserve_topology=True)

    area = area_km2(bacino)
    print(f"Area del bacino: {area:.0f} km²")
    errori = []
    for nome, (lon, lat) in DENTRO.items():
        if not bacino.contains(Point(lon, lat)):
            errori.append(f"{nome} dovrebbe essere DENTRO il bacino")
    for nome, (lon, lat) in FUORI.items():
        if bacino.contains(Point(lon, lat)):
            errori.append(f"{nome} dovrebbe essere FUORI dal bacino")
    if not 150 <= area <= 400:
        errori.append(f"Area {area:.0f} km² poco plausibile per l'Erro")
    if errori:
        print("Il risultato non convince:\n - " + "\n - ".join(errori))
        print("Riprova spostando il punto di chiusura con --lat e --lon.")
        sys.exit(1)

    out = {
        "type": "FeatureCollection",
        "features": [{
            "type": "Feature",
            "properties": {
                "nome": "Bacino del torrente Erro",
                "area_km2": round(area, 1),
                "fonte": "Elaborazione da DEM Copernicus GLO-30 (ESA), chiusura a Melazzo",
            },
            "geometry": mapping(bacino),
        }],
    }
    Path(args.out).parent.mkdir(parents=True, exist_ok=True)
    Path(args.out).write_text(json.dumps(out, separators=(",", ":")), encoding="utf-8")
    print(f"Salvato {args.out}")


if __name__ == "__main__":
    main()
