package com.lumora.ai.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat

data class CameraCapabilities(
    val cameraId: String,
    val hardwareLevel: Int,
    val hardwareLevelName: String,
    val supportsManualSensor: Boolean,
    val supportsRaw: Boolean,
    val supportsBurst: Boolean,
    val isoRange: Range<Int>?,
    val exposureTimeRange: Range<Long>?,
    val minFocusDistance: Float,
    val maxProcessedOutputs: Int,
    val jpegSizes: List<Size>,
    val yuvSizes: List<Size>,
    val rawSizes: List<Size>
)

class Camera2Manager(context: Context) {
    private val appContext = context.applicationContext
    private val cameraManager =
        appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val handler = Handler(Looper.getMainLooper())

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var jpegReader: ImageReader? = null
    private var imageCallback: ((ByteArray) -> Unit)? = null

    fun inspect(lensFacing: Int): CameraCapabilities? {
        return try {
            val id = cameraManager.cameraIdList.firstOrNull { cameraId ->
                cameraManager.getCameraCharacteristics(cameraId)
                    .get(CameraCharacteristics.LENS_FACING) == lensFacing
            } ?: return null

            val characteristics = cameraManager.getCameraCharacteristics(id)
            val map = characteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
            )
            val caps = characteristics.get(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES
            ) ?: intArrayOf()
            val level = characteristics.get(
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
            ) ?: CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED

            val manual = caps.contains(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
            )
            val rawAdvertised = caps.contains(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW
            )
            val rawSizes = if (rawAdvertised) {
                map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList().orEmpty()
            } else emptyList()
            val processedOutputs = characteristics.get(
                CameraCharacteristics.REQUEST_MAX_NUM_OUTPUT_PROC
            ) ?: 1

            CameraCapabilities(
                cameraId = id,
                hardwareLevel = level,
                hardwareLevelName = when (level) {
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                    else -> "UNKNOWN"
                },
                supportsManualSensor = manual,
                supportsRaw = rawAdvertised && rawSizes.isNotEmpty(),
                supportsBurst = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE),
                isoRange = if (manual) characteristics.get(
                    CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE
                ) else null,
                exposureTimeRange = if (manual) characteristics.get(
                    CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE
                ) else null,
                minFocusDistance = characteristics.get(
                    CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE
                ) ?: 0f,
                maxProcessedOutputs = processedOutputs,
                jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty(),
                yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty(),
                rawSizes = rawSizes
            )
        } catch (_: CameraAccessException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    fun openCamera(
        cameraId: String,
        onOpened: (CameraDevice) -> Unit,
        onError: (String) -> Unit
    ) {
        if (ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            onError("Camera permission not granted")
            return
        }
        try {
            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    onOpened(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    onError("Camera disconnected")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    onError("Camera error: " + error)
                }
            }, handler)
        } catch (e: CameraAccessException) {
            onError("Camera access failed: " + e.message)
        } catch (_: SecurityException) {
            onError("Camera permission error")
        }
    }

    fun createJpegPreviewSession(
        previewSurface: Surface,
        jpegSize: Size,
        onJpeg: (ByteArray) -> Unit,
        onReady: () -> Unit,
        onError: (String) -> Unit
    ) {
        val device = cameraDevice ?: run {
            onError("Camera is not open")
            return
        }

        try {
            jpegReader?.close()
            imageCallback = onJpeg
            val reader = ImageReader.newInstance(
                jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2
            )
            jpegReader = reader
            reader.setOnImageAvailableListener({ source ->
                val image: Image = source.acquireNextImage() ?: return@setOnImageAvailableListener
                try {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    imageCallback?.invoke(bytes)
                } finally {
                    image.close()
                }
            }, handler)

            device.createCaptureSession(
                listOf(previewSurface, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        try {
                            val request = device.createCaptureRequest(
                                CameraDevice.TEMPLATE_PREVIEW
                            ).apply {
                                addTarget(previewSurface)
                                set(
                                    CaptureRequest.CONTROL_AF_MODE,
                                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                )
                                set(
                                    CaptureRequest.CONTROL_AE_MODE,
                                    CaptureRequest.CONTROL_AE_MODE_ON
                                )
                            }.build()
                            session.setRepeatingRequest(request, null, handler)
                            onReady()
                        } catch (e: CameraAccessException) {
                            onError("Preview request failed: " + e.message)
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        session.close()
                        onError("Capture session configuration failed")
                    }
                },
                handler
            )
        } catch (e: CameraAccessException) {
            onError("Session error: " + e.message)
        } catch (e: IllegalArgumentException) {
            onError("Unsupported output combination: " + e.message)
        } catch (_: SecurityException) {
            onError("Camera permission error")
        }
    }

    fun captureJpeg(onError: (String) -> Unit = {}) {
        val device = cameraDevice ?: run {
            onError("Camera is not open")
            return
        }
        val session = captureSession ?: run {
            onError("Capture session is not ready")
            return
        }
        val reader = jpegReader ?: run {
            onError("JPEG output is unavailable")
            return
        }

        try {
            val request = device.createCaptureRequest(
                CameraDevice.TEMPLATE_STILL_CAPTURE
            ).apply {
                addTarget(reader.surface)
                set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                set(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
                set(CaptureRequest.JPEG_ORIENTATION, 0)
            }.build()
            session.capture(request, null, handler)
        } catch (e: CameraAccessException) {
            onError("JPEG capture failed: " + e.message)
        } catch (_: IllegalStateException) {
            onError("Camera session is closed")
        }
    }

    fun close() {
        captureSession?.close()
        captureSession = null
        cameraDevice?.close()
        cameraDevice = null
        jpegReader?.close()
        jpegReader = null
        imageCallback = null
    }
}
