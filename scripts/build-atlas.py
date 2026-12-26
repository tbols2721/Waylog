"""Build the optional offline travel index from public-domain Natural Earth vector GeoJSON."""
import base64
import gzip
import json
from pathlib import Path
import sys

src = Path(sys.argv[1])

def features(name):
    return json.loads((src / (name + '.json')).read_bytes())['features']

def simplify(points, tolerance=0.006):
    if len(points) <= 2:
        return points
    x,y = points[0]
    dx,dy = points[-1][0]-x,points[-1][1]-y
    size = dx*dx+dy*dy
    if size:
        peak,i = max((abs((a-x)*dy-(b-y)*dx),i) for i,(a,b) in enumerate(points[1:-1],1))
        if peak*peak < tolerance**2*size:
            return [points[0],points[-1]]
    else:
        i=len(points)//2
    return simplify(points[:i+1])[:-1]+simplify(points[i:])

def polygons(layer):
    for item in features(layer):
        props=item['properties']
        geom=item['geometry']
        if layer=='admin_2_counties':
            label=[props['NAME_ALT'] or props['NAME'],props['REGION']]
        else:
            label=[props['name_en'] or props['name'] or '',props['admin']]
        for poly in geom['coordinates'] if geom['type']=='MultiPolygon' else [geom['coordinates']]:
            rings=[]
            for raw in poly:
                vertices=simplify(raw)
                if len(vertices)<4:
                    vertices=raw
                rings.append([round(z,3) for pair in vertices for z in pair[:2]])
            yield label+rings

atlas={
    'areas': list(polygons('admin_1_states_provinces')),
    'counties': list(polygons('admin_2_counties')),
    'cities': [[p['name'],p['adm0name'],round(p['longitude'],4),round(p['latitude'],4)]
               for p in (f['properties'] for f in features('populated_places_simple'))],
}
packed=gzip.compress(json.dumps(atlas,separators=(',',':'),ensure_ascii=False).encode(),mtime=0)
Path('viewer/atlas.js').write_text('// Simplified Natural Earth 1:10m. Public domain. See viewer/README.txt.\nconst atlasData="'+base64.b64encode(packed).decode()+'";\n')
