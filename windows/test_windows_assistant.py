"""Unit tests for GeoShred MIDI Windows Setup & MPE Connection Assistant."""
import ctypes
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from windows.geoshred_assistant import (
    MIDIINCAPSW,
    format_mpe_short_midi,
    get_local_ip,
    list_midi_inputs,
    note_name,
    run_smoke_test,
)


class GeoShredWindowsAssistantTests(unittest.TestCase):
    def test_midi_incapsw_struct_size(self) -> None:
        self.assertEqual(ctypes.sizeof(MIDIINCAPSW), 76)

    def test_note_naming(self) -> None:
        self.assertEqual(note_name(60), "C4")
        self.assertEqual(note_name(48), "C3")

    def test_decode_mpe_messages(self) -> None:
        # MPE Note On on member channel 2 (0x91), C4 (60), vel 100
        n_msg = format_mpe_short_midi(0x91 | (60 << 8) | (100 << 16))
        self.assertIn("Note ON", n_msg)
        self.assertIn("MPE ch 2", n_msg)
        self.assertIn("C4", n_msg)

        # Pitch bend center (8192 = 0x00 LSB, 0x40 MSB) on ch 2 (0xE1) -> +0.00 st
        pb0 = format_mpe_short_midi(0xE1 | (0x00 << 8) | (0x40 << 16))
        self.assertIn("+0.00 st", pb0)

        # Timbre CC 74
        cc = format_mpe_short_midi(0xB1 | (74 << 8) | (90 << 16))
        self.assertEqual(cc, "Timbre Y   : CC 74 = 90 · ch 2")

    def test_enumeration_and_smoke_gui(self) -> None:
        self.assertIsInstance(list_midi_inputs(), list)
        self.assertTrue(len(get_local_ip()) >= 7)
        self.assertEqual(run_smoke_test(), 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
