[out:json][timeout:120];
area(3605154028)->.tacloban;

(
  relation(area.tacloban)["boundary"="administrative"]["admin_level"="10"];
  relation(area.tacloban)["admin_type:PH"="barangay"];
);

out body geom;
