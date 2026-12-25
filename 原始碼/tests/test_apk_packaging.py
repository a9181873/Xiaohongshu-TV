"""Check the actual deliverable against Android 11+ resource-table requirements."""
from pathlib import Path
import struct
import unittest
import xml.etree.ElementTree as ET
import zipfile


class ApkPackagingTests(unittest.TestCase):
    def test_release_resource_table_is_stored_and_aligned(self):
        source = Path(__file__).resolve().parents[1]
        manifest = ET.parse(source / 'AndroidManifest.xml').getroot()
        version = manifest.attrib['{http://schemas.android.com/apk/res/android}versionName']
        apk = source.parent / f'Xiaohongshu-TV-v{version}.apk'
        with zipfile.ZipFile(apk) as archive:
            self.assertIsNone(archive.testzip(), 'Corrupt APK ZIP entry')
            self.assertIn('classes.dex', archive.namelist())
            resource = archive.getinfo('resources.arsc')
            self.assertEqual(resource.compress_type, zipfile.ZIP_STORED,
                             'Android 11+ rejects a compressed resources.arsc')
            with apk.open('rb') as handle:
                handle.seek(resource.header_offset + 26)
                name_length, extra_length = struct.unpack('<HH', handle.read(4))
            data_offset = resource.header_offset + 30 + name_length + extra_length
            self.assertEqual(data_offset % 4, 0, 'resources.arsc must be 4-byte aligned')


if __name__ == '__main__':
    unittest.main()
