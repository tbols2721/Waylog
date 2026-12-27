"""Rebuild the stand-alone historical overlays from a local source folder. See viewer/data/SOURCES.txt."""
import datetime, json, sys
from pathlib import Path

folder=Path(sys.argv[1])
output=Path("viewer/data")
years=(1800,1900,1914,1945,1960,2000)
# Year and approximate representative locations. Coordinates are not event boundaries.
events=[
    [1871,41.865,-87.642,"Great Chicago Fire"],
    [1893,41.794,-87.581,"World’s Columbian Exposition · Chicago"],
    [1903,36.018,-75.671,"Wright brothers’ powered flight"],
    [1989,52.516,13.378,"Fall of the Berlin Wall · Brandenburg Gate"],
]
for year,lat,lon,city in [
    (1896,37.97,23.74,"Athens"),(1900,48.86,2.35,"Paris"),(1904,38.63,-90.20,"St. Louis"),
    (1908,51.5,-.12,"London"),(1912,59.33,18.06,"Stockholm"),(1920,51.22,4.40,"Antwerp"),
    (1924,48.86,2.35,"Paris"),(1928,52.37,4.9,"Amsterdam"),(1932,34.05,-118.24,"Los Angeles"),
    (1936,52.51,13.4,"Berlin"),(1948,51.5,-.12,"London"),(1952,60.17,24.94,"Helsinki"),
    (1956,-37.81,144.96,"Melbourne"),(1960,41.9,12.49,"Rome"),(1964,35.68,139.7,"Tokyo"),
    (1968,19.43,-99.13,"Mexico City"),(1972,48.14,11.58,"Munich"),(1976,45.5,-73.57,"Montréal"),
    (1980,55.75,37.62,"Moscow"),(1984,34.05,-118.24,"Los Angeles"),(1988,37.57,126.98,"Seoul"),
    (1992,41.39,2.17,"Barcelona"),(1996,33.75,-84.39,"Atlanta"),(2000,-33.87,151.21,"Sydney"),
    (2004,37.97,23.74,"Athens"),(2008,39.9,116.4,"Beijing"),(2012,51.5,-.12,"London"),
    (2016,-22.91,-43.2,"Rio de Janeiro"),(2021,35.68,139.7,"Tokyo"),(2024,48.86,2.35,"Paris")]:
    events.append([year,lat,lon,city+" · Summer Olympics"])
for item in json.loads((folder/'quakes.json').read_bytes())['features']:
    p=item['properties']
    year=datetime.datetime.fromtimestamp(p['time']/1000,datetime.timezone.utc).year
    x,y=item['geometry']['coordinates'][:2]
    events.append([year,y,x,f"Earthquake M{p['mag']} · {p['place']}"])
def js(name,rows):
    # Line-oriented JSON also allows Android to stream each object without executing scripts.
    with (output/(name+'.js')).open('w') as out:
        out.write('// See SOURCES.txt for attribution and licenses.\nwindow.'+name+'=[\n')
        for row in rows:
            out.write(json.dumps(row,separators=(',',':'))+',\n')
        out.write('];\n')
js('historyEvents',sorted(events))
# Reuse the existing public-domain Natural Earth gazetteer for the phone.
import base64, gzip
with (output/'cities.txt').open('w',encoding='utf-8') as cities:
    atlas=json.loads(gzip.decompress(base64.b64decode(Path('viewer/atlas.js').read_text().split('"')[1])))
    for row in atlas['cities']:
        cities.write(json.dumps(row, separators=(',',':'))+'\n')
for year in years:
    records=[]
    for f in json.loads((folder/f'{year}.json').read_bytes())['features']:
        shape=f['geometry']
        if not shape: continue
        for poly in shape['coordinates'] if shape['type']=='MultiPolygon' else [shape['coordinates']]:
            if not poly: continue
            rings=[]
            for r in poly:
                if len(r)<3: continue
                line=[]
                for x,y,*_ in r:
                    if not line or abs(line[-2]-x)+abs(line[-1]-y)>.06:
                        line.extend((round(x,3),round(y,3)))
                if len(line)>=6: rings.append(line)
            if rings: records.append([f['properties'].get('NAME') or 'Unknown',*rings])
    js('world'+str(year),records)
