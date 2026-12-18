# LUMORA AI 0.8.0

Camera UI refresh and computational-photography foundation.

## Included
- Cleaner dark camera-first Compose interface with restrained mint accents.
- Preserved CameraX preview, still capture, silent video recording, camera switching, pinch zoom, tap focus, exposure compensation, and JPEG looks.
- Restored the six shooting recipes in a separate panel.
- Camera2 capability inspection for hardware level, RAW, manual sensor ranges, output sizes, and processed output capacity.
- Direct Camera2 open/preview/JPEG session helper.
- YUV_420_888 to tightly packed I420 frame copier.
- Optional C++ NDK I420 temporal averaging bridge.

## Important limitations
- The C++ method is temporal averaging only. It does not align frames, perform optical flow, bracket exposures, reconstruct highlights, or implement Google HDR+.
- Night and Portrait modes currently expose guidance recipes; multi-frame Night processing and depth estimation are not enabled.
- RAW capability is detected, but DNG writing is not enabled yet.
- Highlights, shadows, and white-balance grading are not yet connected to a full rendering pipeline.
- CameraX remains the active preview/capture backend in this build for compatibility and preservation of working video capture. The Camera2 manager exposes a direct Camera2 session path and reads device characteristics; migration of the production preview path is staged separately.
- A successful CI build is not proof of runtime compatibility on every MediaTek or Snapdragon device. Test on the target phone.

## Build
Use JDK 17, Android SDK, NDK 27.2.12479018, and CMake 3.22.1.
