package sk.altea.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.altea.launcher.data.BackupManager
import sk.altea.launcher.data.MountParser

class MountParserTest {
    private val android10 = """
        /dev/block/dm-0 / ext4 ro,seclabel,relatime 0 0
        tmpfs /mnt tmpfs rw,seclabel,nosuid 0 0
        /data/media /mnt/runtime/default/emulated sdcardfs rw,nosuid 0 0
        /data/media /storage/emulated sdcardfs rw,nosuid 0 0
        /dev/block/vold/public:8,1 /mnt/media_rw/1A2B-3C4D vfat rw,dirsync 0 0
        /mnt/media_rw/1A2B-3C4D /mnt/runtime/default/1A2B-3C4D sdcardfs rw 0 0
        /mnt/media_rw/1A2B-3C4D /storage/1A2B-3C4D sdcardfs rw 0 0
        /dev/block/sda1 /data ext4 rw 0 0
        tmpfs /storage/self tmpfs rw 0 0
    """.trimIndent()

    private fun paths(s: String) = MountParser.parse(s).map { it.path }

    @Test fun findsUsbAndSkipsInternalAndSystem() =
        assertEquals(listOf("/mnt/media_rw/1A2B-3C4D", "/storage/1A2B-3C4D"), paths(android10))

    @Test fun chineseRadioMountPoints() = assertEquals(
        listOf("/storage/usbdisk0", "/mnt/usb_storage/USB_DISK1", "/mnt/usbhost1"),
        paths(
            "/dev/block/sda1 /storage/usbdisk0 vfat rw 0 0\n" +
                "/dev/block/sdb1 /mnt/usb_storage/USB_DISK1 ntfs rw 0 0\n/dev/fuse /mnt/usbhost1 fuseblk rw 0 0",
        ),
    )

    @Test fun allSupportedFileSystems() = listOf("vfat", "exfat", "ntfs", "fuse", "fuseblk", "sdcardfs", "texfat").forEach {
        assertEquals(it, 1, paths("/dev/x /storage/AAAA-BBBB $it rw 0 0").size)
    }

    @Test fun decodesSpacesAndIgnoresGarbage() {
        assertEquals(listOf("/storage/MOJ KLUC"), paths("/dev/x /storage/MOJ\\040KLUC vfat rw 0 0\n\nnezmysel\n/dev/y"))
        assertTrue(paths("tmpfs /storage/AAAA tmpfs rw 0 0\n/dev/x /vendor/usb vfat ro 0 0").isEmpty())
    }

    @Test fun similarNameIsNotExcluded() = assertEquals(listOf("/storage/emulated2"), paths("/dev/x /storage/emulated2 vfat rw 0 0"))

    @Test fun sameDriveOnlyOnceStoragePreferred() {
        assertEquals(listOf("/storage/1A2B-3C4D"), MountParser.mergeRoots(emptyList(), paths(android10)))
        assertEquals(
            listOf("/storage/1A2B-3C4D", "/mnt/usbhost1"),
            MountParser.mergeRoots(listOf("/storage/1A2B-3C4D"), listOf("/mnt/usbhost1", "/mnt/media_rw/1a2b-3c4d")),
        )
    }

    @Test fun rootFromAppDir() {
        assertEquals("/storage/1A2B-3C4D", MountParser.rootOf("/storage/1A2B-3C4D/Android/data/sk.altea.launcher/files"))
        assertEquals(null, MountParser.rootOf("/data/x"))
    }

    @Test fun keepsFiveNewestAndForeignFiles() {
        val names = (1..7).map { "altea_2026-12-0$it.zip" } + listOf("fotka.jpg", "altea_moja.zip", "altea_2026-12-08.zip.tmp")
        assertEquals(
            setOf("altea_2026-12-01.zip", "altea_2026-12-02.zip", "altea_2026-12-08.zip.tmp"),
            BackupManager.namesToPrune(names).toSet(),
        )
    }
}
