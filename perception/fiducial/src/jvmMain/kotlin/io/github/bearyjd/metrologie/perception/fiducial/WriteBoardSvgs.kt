package io.github.bearyjd.metrologie.perception.fiducial

import java.io.File

/** Dev tool entry point (`./gradlew :perception:fiducial:writeBoardSvgs`): writes the printable placeholder boards (SVG and exact-size PDF) into the directory given as the only argument. */
public object WriteBoardSvgs {
    @JvmStatic
    public fun main(args: Array<String>) {
        require(args.size == 1) { "usage: WriteBoardSvgs <output dir>" }
        val dir = File(args[0]).also { it.mkdirs() }
        for (page in listOf(PageSize.A4, PageSize.LETTER)) {
            File(dir, "metrologie-board-${page.name.lowercase()}.svg").writeText(BoardSvg.render(BoardLayout.PLACEHOLDER, page))
            File(dir, "metrologie-board-${page.name.lowercase()}.pdf").writeBytes(BoardPdf.render(BoardLayout.PLACEHOLDER, page))
        }
    }
}
