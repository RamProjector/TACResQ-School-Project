"""Guard native incident photo viewer touch behavior and dispatcher integration."""
from pathlib import Path

viewer = Path("app/src/main/java/com/tacresq/app/ui/common/ZoomableIncidentImage.kt").read_text()
dispatcher = Path("app/src/main/java/com/tacresq/app/ui/dispatcher/DispatcherScreen.kt").read_text()
requester = Path("app/src/main/java/com/tacresq/app/ui/requester/RequesterScreen.kt").read_text()
responder = Path("app/src/main/java/com/tacresq/app/ui/responder/ResponderScreen.kt").read_text()
api = Path("app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text()
repository = Path("app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text()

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
if "onStreamVideo: suspend (String) -> Result<String>" not in dispatcher:
    missing.append("shared incident review accepts a streaming URL provider")
if "onStreamVideo = vm::streamIncidentMedia" not in dispatcher or "onStreamVideo = vm::streamIncidentMedia" not in responder:
    missing.append("dispatcher and assigned responder reviews use the authenticated streaming provider")
if 'setVideoURI(Uri.parse(streamUrl))' not in dispatcher:
    missing.append("incident videos play from the signed streaming URL instead of requiring a local file")
if '"Stream video"' not in dispatcher or '"Download for offline"' not in dispatcher:
    missing.append("streaming is the primary video action and downloading remains an explicit offline fallback")
if "createSignedIncidentMediaUrl" not in api or '@POST("storage/v1/object/sign/{bucket}/{path}")' not in api:
    missing.append("video playback uses Supabase private Storage signed URLs")
if "CreateSignedIncidentMediaUrlRequest(expiresIn = 900)" not in api:
    missing.append("video stream URLs are short-lived")
if "mediaApi.createSignedIncidentMediaUrl(path)" not in repository:
    missing.append("repository exposes signed video URL creation")
if "Retry stream" not in dispatcher or "onRelease = { it.stopPlayback() }" not in dispatcher:
    missing.append("video playback supports stream retry and releases the native player")
if "onDismissRequest = { closeAttachmentViewer() }" not in dispatcher or "videoStreamUrls = videoStreamUrls - attachment.attachmentId" not in dispatcher:
    missing.append("closing the viewer releases its short-lived signed playback URL from UI state")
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
if "onSwipePrevious =" not in requester or "onSwipeNext =" not in requester:
    missing.append("requester media preview wires previous/next swipe navigation")
for surface, source in (("dispatcher", dispatcher), ("requester", requester)):
    if "setMediaController(controls)" not in source or "setOnPreparedListener" not in source:
        missing.append(f"{surface} video preview must use native playback controls")
if "setOnErrorListener" not in requester:
    missing.append("requester video preview reports playback failures")
if "IncidentReviewScreen(" not in responder or "attachments = if (isClaimable) emptyList()" not in responder or "onDownload = vm::downloadIncidentMedia" not in responder:
    missing.append("responders open the shared role-scoped review page with their private incident evidence")
if "loadIncidentEvidence(incident.id)" not in responder or "downloadIncidentMedia(path: String)" not in responder:
    missing.append("responder review loads evidence through the existing role-scoped repository path")
if "ZoomableIncidentImage(" not in dispatcher or "decodeIncidentMediaBitmap(it)" not in dispatcher:
    missing.append("the shared responder review uses the bounded photo decoder and zoomable viewer")
if "AndroidView(" not in dispatcher or "setMediaController(controls)" not in dispatcher or "setOnPreparedListener" not in dispatcher:
    missing.append("the shared responder review uses native video playback controls")
if "onRetry = { vm.loadIncidentEvidence(incident.id) }" not in responder or "error = if (isClaimable) null" not in responder:
    missing.append("assigned responder review retains an explicit evidence retry and claimable items avoid unauthorized media reads")
if "Evidence attachments become available after the incident is assigned to you." not in responder:
    missing.append("claimable incident review explains the assignment-only media boundary")
if missing:
    raise SystemExit("Incident media viewer contract failed: " + ", ".join(missing))
print("PASS: incident media viewer contract.")
