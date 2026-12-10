from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

def read(path: str) -> str:
    return (ROOT / path).read_text(encoding="utf-8")

policy = read("app/src/main/java/com/tacresq/app/data/maps/OpenFreeMapNetworkPolicy.kt")
manager = read("app/src/main/java/com/tacresq/app/data/maps/OfflineMapRegionManager.kt")
sheet = read("app/src/main/java/com/tacresq/app/ui/maps/OfflineMapDownloadSheet.kt")
gps_map = read("app/src/main/java/com/tacresq/app/ui/GpsMapScreen.kt")
app = read("app/src/main/java/com/tacresq/app/TacResqApp.kt")
container = read("app/src/main/java/com/tacresq/app/AppContainer.kt")

checks = {
    "MapLibre receives the custom OpenFreeMap request client before the app container is created":
        app.index("OpenFreeMapNetworkPolicy.install(this)") < app.index("container = AppContainer(this)"),
    "all OpenFreeMap requests identify TACResQ with an application User-Agent":
        'private const val USER_AGENT = "TACResQ-Android/1.0"' in policy and "header(\"User-Agent\", USER_AGENT)" in policy,
    "offline requests are isolated from ordinary map requests":
        'queryParameter("offline") == "true"' in policy and "offlineClient.newCall(request)" in policy and "onlineClient.newCall(request)" in policy,
    "offline requests are capped at four concurrent calls":
        "maxRequests = MAX_CONCURRENT_DOWNLOAD_REQUESTS" in policy
        and "maxRequestsPerHost = MAX_CONCURRENT_DOWNLOAD_REQUESTS" in policy
        and "MAX_CONCURRENT_DOWNLOAD_REQUESTS = 4" in policy,
    "offline requests reserve declared response bytes before body consumption":
        "body.contentLength()" in policy and "if (!reserve(contentLength))" in policy
        and "BudgetedResponseBody" in policy,
    "unknown-length and non-OpenFreeMap offline resources fail closed":
        "contentLength < 0L" in policy
        and "style references an unapproved tile host" in policy,
    "provider download size is capped at 50 MB":
        "MAX_DOWNLOAD_BYTES = 50L * 1024L * 1024L" in policy
        and "MAX_BYTES_PER_DOWNLOAD = OpenFreeMapNetworkPolicy.MAX_DOWNLOAD_BYTES" in manager,
    "each user-started area is preflighted against the 3,000 tile limit":
        "MAX_TILES_PER_DOWNLOAD = 3_000L" in manager
        and "estimateTileCount(bounds, minZoom, maxZoom)" in manager
        and "estimatedTiles in 1L..MAX_TILES_PER_DOWNLOAD" in manager,
    "MapLibre region requests use the app's actual Liberty style and visible bounds":
        'STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"' in manager
        and "OfflineTilePyramidRegionDefinition(" in manager
        and "bounds," in manager,
    "offline database tile limit includes already saved regions plus one bounded download":
        "existingTileCount + MAX_TILES_PER_DOWNLOAD" in manager
        and "setOfflineMapboxTileCountLimit" in manager,
    "interrupted incomplete regions are stopped and removed on startup":
        "cleanupInterruptedDownloads()" in manager
        and "if (!status.isComplete)" in manager
        and "region.setDownloadState(OfflineRegion.STATE_INACTIVE)" in manager,
    "download completion and limit breaches stop the download budget":
        "status.isComplete" in manager
        and "endUserStartedDownload()" in manager
        and "abortRegion(region" in manager,
    "offline areas can be deleted by the user":
        "suspend fun deleteRegion(regionId: Long)" in manager
        and "region.delete(" in manager,
    "GPS map exposes the current-area offline download action":
        "onDownloadOfflineMap = ::openOfflineMapSheet" in gps_map
        and "OfflineMapDownloadSheet(" in gps_map,
    "offline map UI states that live incident and responder data still need connectivity":
        "Incident records, responder locations, and live updates still require a connection." in sheet,
    "offline map manager is app-scoped rather than recreated with each sheet":
        "val offlineMapRegions = OfflineMapRegionManager(appContext)" in container,
}

for label, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'} {label}")

if not all(checks.values()):
    raise SystemExit(1)

print(f"Offline map download contract checks passed: {len(checks)}.")
