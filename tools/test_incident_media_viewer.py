"""Guard native incident photo viewer touch behavior and dispatcher integration."""
from pathlib import Path

viewer = Path("app/src/main/java/com/tacresq/app/ui/common/ZoomableIncidentImage.kt").read_text()
dispatcher = Path("app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()
requester = Path("app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
responder = Path("app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text()

required = (
    "rememberTransformableState",
    ".transformable(transformState)",
    "scale = 2.5f",
    "scale = 1f",
    "scaleX = scale",
    "scaleY = scale",
    "translationX = translation.x",
    "translationY = translation.y",
    "horizontalLimit",
    "verticalLimit",
    "onSwipePrevious",
    "onSwipeNext",
    "multiTouch",
    "Reset zoom",
)
missing = [item for item in required if item not in viewer]
if "ZoomableIncidentImage(" not in dispatcher:
    missing.append("dispatcher incident review uses shared zoomable image")
if "onSwipePrevious =" not in dispatcher or "onSwipeNext =" not in dispatcher:
    missing.append("dispatcher incident review wires previous/next swipe navigation")
if "ZoomableIncidentImage(" not in requester:
    missing.append("requester media preview uses the shared zoomable image")
if "decodeIncidentMediaBitmap(bytes)" not in requester or "decodeIncidentMediaBitmap(it)" not in dispatcher:
    missing.append("requester and dispatcher use the bounded shared photo decoder")
if "while (bounds.outWidth / sample > 2200" not in viewer:
    missing.append("photo decoding bounds memory before touch zoom")
video_thumbnail_contract = (
    "fun extractIncidentVideoThumbnail(videoPath: String): ImageBitmap?",
    "MediaMetadataRetriever()",
    "getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)",
    "retriever.release()",
    "maxDimension = 1280",
    "fun IncidentVideoThumbnail(",
    '"VIDEO"',
)
for item in video_thumbnail_contract:
    if item not in viewer:
        missing.append(f"shared video thumbnail extractor missing {item}")
if "IncidentVideoThumbnail(" not in dispatcher or "videoPath = videoPath" not in dispatcher:
    missing.append("dispatcher evidence cards show extracted video thumbnails")
if "IncidentVideoThumbnail(" not in requester or "videoPath = path" not in requester:
    missing.append("requester edit preview shows extracted video thumbnails")
if "IncidentVideoThumbnail(" not in responder or "videoPath = videoPath" not in responder:
    missing.append("responder evidence preview shows extracted video thumbnails")
if "setOnPreparedListener" not in requester or "setOnPreparedListener" not in responder:
    missing.append("video thumbnail additions preserve native video playback")
if "onSwipePrevious =" not in requester or "onSwipeNext =" not in requester:
    missing.append("requester media preview wires previous/next swipe navigation")
for surface, source in (("dispatcher", dispatcher), ("requester", requester)):
    if "setMediaController(controls)" not in source or "setOnPreparedListener" not in source:
        missing.append(f"{surface} video preview must use native playback controls")
if "setOnErrorListener" not in requester:
    missing.append("requester video preview reports playback failures")
if "View request evidence" not in responder or "loadIncidentEvidence(incident.id)" not in responder:
    missing.append("assigned responders can load request evidence from their incident card")
if "downloadIncidentMedia(attachment.storagePath)" not in responder:
    missing.append("responder evidence is downloaded from the private request-media bucket")
if "ZoomableIncidentImage(" not in responder or "decodeIncidentMediaBitmap(bytes)" not in responder:
    missing.append("responder photos use the bounded shared image decoder and zoomable viewer")
if "setMediaController(controls)" not in responder or "setOnPreparedListener" not in responder or "setOnErrorListener" not in responder:
    missing.append("responder video evidence uses native playback controls and reports playback failures")
if "var previewDownloadJob by remember { mutableStateOf<Job?>(null) }" not in responder:
    missing.append("responder evidence preview tracks its cancellable download job")
if "previewDownloadJob?.cancel()" not in responder or "fun dismissEvidencePreview()" not in responder:
    missing.append("closing or replacing a responder preview cancels its in-flight download")
if "DisposableEffect(Unit)" not in responder or "onDispose { previewDownloadJob?.cancel() }" not in responder:
    missing.append("leaving the responder screen cancels outstanding evidence downloads")
if "preparedVideoFile?.delete()" not in responder or "preparedVideoFile = file" not in responder:
    missing.append("partial responder video files are removed when preparation fails or is cancelled")
if "if (!isActive) return@launch" not in responder:
    missing.append("cancelled responder previews cannot publish stale media into a closed viewer")
if "if (!isActive || previewingEvidence != attachment) return@launch" not in responder:
    missing.append("superseded responder downloads cannot overwrite a newer preview")
if missing:
    raise SystemExit("Incident media viewer contract failed: " + ", ".join(missing))
print("PASS: incident media viewer contract.")
