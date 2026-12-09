[out:json][timeout:120];
area(3605154028)->.tacloban;

(
  nwr(area.tacloban)["amenity"~"^(hospital|clinic|doctors|dentist|pharmacy|police|fire_station|school|college|university|townhall|community_centre|place_of_worship|marketplace|bus_station|ferry_terminal)$"];
  nwr(area.tacloban)["healthcare"];
  nwr(area.tacloban)["emergency"~"^(ambulance_station|fire_service|assembly_point|disaster_response|disaster_help_point|access_point)$"];
  nwr(area.tacloban)["highway"="emergency_access_point"];
  nwr(area.tacloban)["social_facility"="shelter"];
  nwr(area.tacloban)["emergency:social_facility"="shelter"];
  nwr(area.tacloban)["evacuation_center"];
  nwr(area.tacloban)["government"="emergency"];
  nwr(area.tacloban)["public_transport"~"^(station|platform)$"];
  nwr(area.tacloban)["tourism"~"^(museum|attraction|viewpoint)$"];
  nwr(area.tacloban)["historic"~"^(monument|memorial|wayside_shrine|building)$"];
  nwr(area.tacloban)["leisure"~"^(park|recreation_ground|garden)$"];
  nwr(area.tacloban)["office"~"^(government|administrative)$"];
  nwr(area.tacloban)["building"~"^(civic|government|public)$"];
  nwr(area.tacloban)["man_made"="bridge"];
  nwr(area.tacloban)["bridge:name"];
  nwr(area.tacloban)["bridge"]["name"~"bridge|viaduct|flyover",i];
);

out center tags;
