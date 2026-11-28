package com.music.bitchord.desktop.edgedrop

import com.music.bitchord.desktop.DesktopTrackLog
import java.awt.Component
import java.awt.Cursor
import java.awt.Point
import java.awt.Window
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.dnd.DnDConstants
import java.awt.dnd.DragGestureEvent
import java.awt.dnd.DragGestureListener
import java.awt.EventQueue
import java.awt.dnd.DragGestureRecognizer
import java.awt.dnd.DragSource
import java.awt.dnd.DragSourceAdapter
import java.awt.dnd.DragSourceDropEvent
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/**
 * Bridges native Windows OLE drag-in & drag-out through AWT [DragSource] and [DropTarget].
 *  - Drag-Out: stages real files (or image/text files) from [EdgeDropStore] or local audio tracks
 *    and invokes native OLE drag (`javaFileListFlavor` + string/image fallback).
 *  - Drag-In: installs an OS [DropTarget] onto the Compose edge window to import files/links/text.
 */
object EdgeDropDragBridge {

    fun installDropTarget(
        window: Window,
        onDragHoverChanged: (Boolean) -> Unit,
        onFilesDropped: (List<File>) -> Unit,
        onTextDropped: (String) -> Unit,
    ) {
        DropTarget(
            window,
            DnDConstants.ACTION_COPY_OR_MOVE,
            object : DropTargetAdapter() {
                override fun dragEnter(dtde: DropTargetDragEvent) {
                    if (supports(dtde.transferable)) {
                        onDragHoverChanged(true)
                        dtde.acceptDrag(DnDConstants.ACTION_COPY)
                    } else {
                        dtde.rejectDrag()
                    }
                }

                override fun dragOver(dtde: DropTargetDragEvent) {
                    if (supports(dtde.transferable)) {
                        onDragHoverChanged(true)
                        dtde.acceptDrag(DnDConstants.ACTION_COPY)
                    } else {
                        dtde.rejectDrag()
                    }
                }

                override fun dragExit(dte: DropTargetEvent) {
                    onDragHoverChanged(false)
                }

                override fun drop(dtde: DropTargetDropEvent) {
                    onDragHoverChanged(false)
                    runCatching {
                        val tr = dtde.transferable
                        when {
                            tr.isDataFlavorSupported(DataFlavor.javaFileListFlavor) -> {
                                dtde.acceptDrop(DnDConstants.ACTION_COPY)
                                @Suppress("UNCHECKED_CAST")
                                val files = (tr.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>).orEmpty()
                                    .filter { it.exists() }
                                if (files.isNotEmpty()) onFilesDropped(files)
                                dtde.dropComplete(true)
                            }
                            tr.isDataFlavorSupported(DataFlavor.stringFlavor) -> {
                                dtde.acceptDrop(DnDConstants.ACTION_COPY)
                                val text = (tr.getTransferData(DataFlavor.stringFlavor) as? String).orEmpty()
                                if (text.isNotBlank()) onTextDropped(text)
                                dtde.dropComplete(true)
                            }
                            else -> dtde.rejectDrop()
                        }
                    }.onFailure {
                        DesktopTrackLog.log("EdgeDrop drop failed: ${it.message}")
                        runCatching { dtde.dropComplete(false) }
                    }
                }

                private fun supports(tr: Transferable): Boolean =
                    tr.isDataFlavorSupported(DataFlavor.javaFileListFlavor) ||
                        tr.isDataFlavorSupported(DataFlavor.stringFlavor)
            },
            true,
        )
    }

    /**
     * Initiates an OS-level OLE drag operation from an AWT window component.
     * Temporarily lowers always-on-top z-order via [EdgeDropWin32.setOwnDragActive] so the DWM
     * drag image renders above our drawer rather than underneath it.
     */
    fun startNativeDragOut(
        ownerWindow: Window,
        store: EdgeDropStore,
        request: DragSubRequest,
        onComplete: (droppedOutside: Boolean) -> Unit = {},
    ) {
        val stagedPaths = store.stageFilesForTransfer(request)
        val item = store.get(request.itemId)
        val textContent = if (item?.kind == EdgeItemKind.TEXT) store.getFullText(item.id) else null
        startNativeFilesOrTextDrag(
            ownerWindow = ownerWindow,
            files = stagedPaths,
            textFallback = textContent,
            onComplete = onComplete,
        )
    }

    fun startNativeFilesOrTextDrag(
        ownerWindow: Window,
        files: List<Path>,
        textFallback: String? = null,
        onComplete: (droppedOutside: Boolean) -> Unit = {},
    ) {
        val existingFiles = files.map { it.toAbsolutePath().toFile() }.filter { it.exists() }
        val singleImage = existingFiles.singleOrNull()?.takeIf { f ->
            f.extension.lowercase() in setOf("png", "jpg", "jpeg", "gif", "bmp")
        }?.let { runCatching { ImageIO.read(it) }.getOrNull() }

        val transferable = when {
            existingFiles.isNotEmpty() -> object : Transferable {
                private val flavors = buildList {
                    add(DataFlavor.javaFileListFlavor)
                    if (singleImage != null) add(DataFlavor.imageFlavor)
                    if (!textFallback.isNullOrBlank()) add(DataFlavor.stringFlavor)
                }.toTypedArray()

                override fun getTransferDataFlavors(): Array<DataFlavor> = flavors
                override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor in flavors
                override fun getTransferData(flavor: DataFlavor): Any = when (flavor) {
                    DataFlavor.javaFileListFlavor -> existingFiles
                    DataFlavor.imageFlavor -> singleImage ?: throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
                    DataFlavor.stringFlavor -> textFallback ?: throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
                    else -> throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
                }
            }
            !textFallback.isNullOrBlank() -> StringSelection(textFallback)
            else -> return
        }

        val dragSource = DragSource.getDefaultDragSource()
        val comp: Component = (ownerWindow as? javax.swing.RootPaneContainer)?.contentPane ?: ownerWindow
        val pointer = runCatching {
            val pos = java.awt.MouseInfo.getPointerInfo().location
            val winLoc = comp.locationOnScreen
            Point((pos.x - winLoc.x).coerceAtLeast(1), (pos.y - winLoc.y).coerceAtLeast(1))
        }.getOrDefault(Point(20, 20))

        val triggerEvent = MouseEvent(
            comp,
            MouseEvent.MOUSE_DRAGGED,
            System.currentTimeMillis(),
            InputEvent.BUTTON1_DOWN_MASK,
            pointer.x,
            pointer.y,
            1,
            false,
        )

        val kickDrag = Runnable {
            EdgeDropWin32.setOwnDragActive(true)
            EdgeDropWin32.suspendAlwaysOnTopForDrag(ownerWindow, true)
            runCatching {
                val recognizer = object : DragGestureRecognizer(
                    dragSource,
                    comp,
                    DnDConstants.ACTION_COPY_OR_MOVE,
                    DragGestureListener {},
                ) {
                    override fun registerListeners() {}
                    override fun unregisterListeners() {}
                }
                val gestureEvent = DragGestureEvent(
                    recognizer,
                    DnDConstants.ACTION_COPY,
                    pointer,
                    listOf(triggerEvent),
                )
                dragSource.startDrag(
                    gestureEvent,
                    DragSource.DefaultCopyDrop,
                    singleImage,
                    Point(0, 0),
                    transferable,
                    object : DragSourceAdapter() {
                        override fun dragDropEnd(dsde: DragSourceDropEvent) {
                            EdgeDropWin32.setOwnDragActive(false)
                            EdgeDropWin32.suspendAlwaysOnTopForDrag(ownerWindow, false)
                            val pt = runCatching { java.awt.MouseInfo.getPointerInfo().location }.getOrNull()
                            val insideOwner = pt != null && ownerWindow.bounds.contains(pt)
                            onComplete(dsde.dropSuccess && !insideOwner)
                        }
                    },
                )
            }.onFailure {
                EdgeDropWin32.setOwnDragActive(false)
                EdgeDropWin32.suspendAlwaysOnTopForDrag(ownerWindow, false)
                DesktopTrackLog.log("EdgeDrop startNativeDragOut failed: ${it.message}")
                runCatching { ownerWindow.cursor = Cursor.getDefaultCursor() }
            }
        }

        if (EventQueue.isDispatchThread()) {
            kickDrag.run()
        } else {
            EventQueue.invokeLater(kickDrag)
        }
    }
}
