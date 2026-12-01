#!/usr/bin/env python3
"""Builds the seed of free places in Trójmiasto (Gdańsk, Sopot, Gdynia) from OpenStreetMap.

    python scripts/import-free-places.py                 # asks the Overpass API
    python scripts/import-free-places.py --input raw.json  # uses a saved Overpass answer (no network)

Writes src/main/resources/seed/free-places-trojmiasto.json. Run it by hand and review the diff; CI never runs it.

What is taken (only objects with a name, never with fee=yes or private access):
  * tourism=viewpoint                       -> VIEWPOINT
  * amenity=marketplace                     -> FAIR
  * historic=<a building or structure>      -> ARCHITECTURE, if the object has a wikidata tag (a notable one)
  * historic=<monument, ship, site ...>     -> CULTURE, with wikidata
  * tourism=attraction                      -> CULTURE, with wikidata
Memorial plaques, wayside shrines and crosses, graves and historic=yes are left out: there are hundreds and most are
not a place to go to.

Names come from OSM. Short descriptions are written here, per kind of object; nothing is copied from other sites.
The data is © OpenStreetMap contributors, ODbL 1.0; the seed says so and keeps the date of the OSM data.
"""
import argparse
import json
import sys
import urllib.parse
import urllib.request
from pathlib import Path

OVERPASS = "https://overpass-api.de/api/interpreter"
# south, west, north, east: Gdańsk, Sopot and Gdynia
BBOX = (54.27, 18.43, 54.62, 18.80)
QUERY = """[out:json][timeout:90];
(
  nwr["tourism"="viewpoint"]["name"]({b});
  nwr["tourism"="attraction"]["name"]({b});
  nwr["historic"]["name"]({b});
  nwr["amenity"="marketplace"]["name"]({b});
);
out center tags;
""".format(b=",".join(str(v) for v in BBOX))

ARCHITECTURE = {"castle", "city_gate", "gate", "citywalls", "fort", "fortification", "ruins", "granary", "manor",
                "townhall", "monastery", "church", "building"}
CULTURE = {"monument", "ship", "battlefield", "archaeological_site"}

# Our own short texts (at most 160 characters, the limit of short_description).
DESCRIPTIONS = {
    "viewpoint": "Смотровая точка с открытым видом. Прийти и посмотреть можно бесплатно в любое время.",
    "marketplace": "Городской рынок. Вход свободный, платите только за покупки.",
    "castle": "Замок или его сохранившаяся часть. Снаружи и с прилегающей территории смотреть бесплатно.",
    "city_gate": "Историческая городская брама. Пройти через неё и осмотреть снаружи можно бесплатно.",
    "gate": "Историческая брама. Осмотр снаружи бесплатный.",
    "citywalls": "Фрагмент старых городских стен. Осмотр снаружи бесплатный.",
    "fort": "Укрепление прошлых веков. Территорию снаружи можно осмотреть бесплатно.",
    "fortification": "Остатки городских укреплений. Осмотр снаружи бесплатный.",
    "ruins": "Руины исторического сооружения под открытым небом. Посмотреть можно бесплатно.",
    "granary": "Старый портовый амбар, памятник торгового прошлого города. Осмотр снаружи бесплатный.",
    "manor": "Историческая усадьба. Здание и парк вокруг можно осмотреть снаружи бесплатно.",
    "townhall": "Историческая ратуша. Фасад и площадь перед ней можно осмотреть бесплатно.",
    "monastery": "Исторический монастырский комплекс. Осмотр снаружи бесплатный.",
    "church": "Исторический храм. Снаружи смотреть бесплатно; внутрь — во время, открытое для посетителей.",
    "building": "Историческое здание, памятник архитектуры. Осмотр снаружи бесплатный.",
    "monument": "Памятник под открытым небом. Подойти и посмотреть можно бесплатно.",
    "ship": "Исторический корабль у причала. Посмотреть с набережной можно бесплатно.",
    "battlefield": "Место исторического сражения. Территорию можно осмотреть бесплатно.",
    "archaeological_site": "Археологический памятник под открытым небом. Посмотреть можно бесплатно.",
    "attraction": "Известное место Труймяста. Снаружи и с прилегающей территории смотреть бесплатно.",
}


def classify(tags):
    """(category, kind of object) or None when the object is not taken."""
    if tags.get("fee") == "yes" or tags.get("access") in ("private", "no"):
        return None
    if tags.get("tourism") == "viewpoint":
        return "VIEWPOINT", "viewpoint"
    if tags.get("amenity") == "marketplace":
        return "FAIR", "marketplace"
    notable = bool(tags.get("wikidata"))
    historic = tags.get("historic")
    if notable and historic in ARCHITECTURE:
        return "ARCHITECTURE", historic
    if notable and historic in CULTURE:
        return "CULTURE", historic
    if notable and tags.get("tourism") == "attraction":
        return "CULTURE", "attraction"
    return None


def places(answer):
    taken = {}
    for element in answer["elements"]:
        tags = element.get("tags", {})
        found = classify(tags)
        if found is None:
            continue
        lat = element.get("lat", element.get("center", {}).get("lat"))
        lon = element.get("lon", element.get("center", {}).get("lon"))
        if lat is None or lon is None:
            continue
        category, kind = found
        name = tags["name"].strip()[:200]
        # the same place mapped twice (a node and a building) counts once
        key = (name.lower(), round(lat, 3), round(lon, 3))
        if key in taken:
            continue
        taken[key] = {
            "ref": f"osm:{element['type']}/{element['id']}",
            "title": name,
            "category": category,
            "latitude": round(lat, 6),
            "longitude": round(lon, 6),
            "shortDescription": DESCRIPTIONS[kind],
        }
    return sorted(taken.values(), key=lambda place: place["ref"])


def fetch():
    body = urllib.parse.urlencode({"data": QUERY}).encode()
    request = urllib.request.Request(OVERPASS, data=body, headers={"User-Agent": "eventsbooking-import/1.0"})
    with urllib.request.urlopen(request, timeout=180) as response:
        return json.load(response)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", help="a saved Overpass answer instead of asking the API")
    parser.add_argument("--output", default=str(Path(__file__).resolve().parent.parent
                                                / "src/main/resources/seed/free-places-trojmiasto.json"))
    args = parser.parse_args()

    answer = json.loads(Path(args.input).read_text(encoding="utf-8")) if args.input else fetch()
    exported = answer.get("osm3s", {}).get("timestamp_osm_base")
    if not exported:
        sys.exit("The Overpass answer has no osm3s.timestamp_osm_base: cannot date the data")
    seed = {
        "source": "OpenStreetMap via the Overpass API, scripts/import-free-places.py",
        "license": "© OpenStreetMap contributors, ODbL 1.0 (https://www.openstreetmap.org/copyright)",
        "osmDataAt": exported,
        "bbox": {"south": BBOX[0], "west": BBOX[1], "north": BBOX[2], "east": BBOX[3]},
        "places": places(answer),
    }
    Path(args.output).parent.mkdir(parents=True, exist_ok=True)
    Path(args.output).write_text(json.dumps(seed, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"{len(seed['places'])} places, OSM data of {exported} -> {args.output}")


if __name__ == "__main__":
    main()
