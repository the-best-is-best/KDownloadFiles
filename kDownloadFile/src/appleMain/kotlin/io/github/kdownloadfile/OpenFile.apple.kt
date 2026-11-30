package io.github.kdownloadfile

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSLog
import platform.Foundation.NSURL
import platform.QuickLook.QLPreviewController
import platform.QuickLook.QLPreviewControllerDataSourceProtocol
import platform.QuickLook.QLPreviewItemProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSInteger
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Shows the file with Quick Look (`QLPreviewController`) on top of the app's current screen. */
@OptIn(ExperimentalForeignApi::class)
actual fun openFile(filePath: String) {
    if (!NSFileManager.defaultManager.fileExistsAtPath(filePath)) {
        log("file does not exist: $filePath")
        return
    }
    dispatch_async(dispatch_get_main_queue()) {
        val presenter = topViewController() ?: run {
            log("no screen to show the file on")
            return@dispatch_async
        }
        val source = PreviewSource(NSURL.fileURLWithPath(filePath))
        // QLPreviewController keeps its data source weakly, so it is kept here while shown.
        shownPreview = source
        val preview = QLPreviewController()
        preview.dataSource = source
        presenter.presentViewController(preview, animated = true) {
            if (preview.presentingViewController == null) {
                log("${presenter.description} did not show the preview")
            }
        }
    }
}

private var shownPreview: PreviewSource? = null

private class PreviewSource(private val url: NSURL) : NSObject(), QLPreviewControllerDataSourceProtocol {
    override fun numberOfPreviewItemsInPreviewController(controller: QLPreviewController): NSInteger = 1

    override fun previewController(
        controller: QLPreviewController,
        previewItemAtIndex: NSInteger,
    ): QLPreviewItemProtocol = PreviewItem(url)
}

// NSURL conforms to QLPreviewItem only through an Objective-C category, so casting it
// to QLPreviewItemProtocol throws TypeCastException in Kotlin and crashes the app.
private class PreviewItem(private val url: NSURL) : NSObject(), QLPreviewItemProtocol {
    override fun previewItemURL(): NSURL = url
}

/** The screen on top: the key window's root, then whatever it presents. */
private fun topViewController(): UIViewController? {
    val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
    val windows = (scenes.filter { it.activationState == UISceneActivationStateForegroundActive } + scenes)
        .flatMap { scene -> scene.windows.filterIsInstance<UIWindow>() }
    val window = windows.firstOrNull { it.isKeyWindow() }
        ?: windows.firstOrNull { it.rootViewController?.viewIfLoaded?.window != null }
    var top = window?.rootViewController
    while (true) {
        val next = top?.presentedViewController ?: break
        if (next.isBeingDismissed()) break
        top = next
    }
    return top
}

// The message is not passed as a format argument, so "%" has to be escaped.
private fun log(message: String) = NSLog("KDownloadFile: openFile: $message".replace("%", "%%"))
