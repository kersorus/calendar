"""Exercise the documented 1.0 transfer on a disposable Android emulator."""
from contextlib import closing
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import transfer_v1 as transfer


def check_in_place(previous_apk, sync_apk, new_apk):
    adb = transfer.adb
    adb("install", "-g", previous_apk)
    transfer.launch()
    adb("shell", "am", "force-stop", transfer.PACKAGE)
    with tempfile.TemporaryDirectory() as temp:
        directory = Path(temp)
        original = transfer.snapshot(directory)
        with closing(sqlite3.connect(original)) as db:
            assert db.execute("PRAGMA user_version").fetchone() == (2,)
            db.execute("INSERT INTO events(id,title,first_day,start_min,end_min,interval_days,weekdays,color,last_day,meal,note)"
                       " VALUES(1,'Полив',20000,600,-1,1,0,-1,20100,2,'С кухни')")
            db.execute("INSERT INTO progress VALUES(1,20000,1,3)")
            db.execute("INSERT INTO palette(color,name) VALUES(-42,'Мой цвет')")
            db.commit()
        transfer.app_shell("cd databases && rm -f reminders.db-wal reminders.db-shm reminders.db-journal "
                           "&& cat > reminders.db", data=original.read_bytes())
        adb("install", "-r", "-g", sync_apk)
        transfer.launch()
        adb("shell", "am", "force-stop", transfer.PACKAGE)
        intermediate = directory / "v12"
        intermediate.mkdir()
        with closing(sqlite3.connect(transfer.snapshot(intermediate))) as db:
            before = list(db.execute("SELECT * FROM edits ORDER BY kind,k,day"))
            assert len(before) == 3
        adb("install", "-r", "-g", new_apk)
        transfer.launch()
        adb("shell", "am", "force-stop", transfer.PACKAGE)
        target = directory / "updated"
        target.mkdir()
        with closing(sqlite3.connect(transfer.snapshot(target))) as db:
            assert transfer.inspect(db) == (3, 1, 1)
            assert db.execute("SELECT title,last_day,meal,note FROM events").fetchone() == ("Полив", 20100, 2, "С кухни")
            assert db.execute("SELECT done,sent FROM progress").fetchone() == (1, 3)
            assert db.execute("SELECT color,name FROM palette").fetchone() == (-42, "Мой цвет")
            assert list(db.execute("SELECT * FROM edits ORDER BY kind,k,day")) == before
    adb("uninstall", transfer.PACKAGE)
    print("Verified signed in-place upgrades from 1.1 through 1.2 to 1.3 with events, completion and palette.")


def main(old_apk, previous_apk, sync_apk, new_apk):
    adb = transfer.adb
    package = transfer.PACKAGE
    if not adb("get-serialno").strip().startswith(b"emulator-") or adb(
            "shell", "getprop", "ro.hardware").strip() not in (b"ranchu", b"goldfish"):
        raise RuntimeError("The test requires a disposable emulator")
    adb("install", "-g", old_apk)
    transfer.launch()
    adb("shell", "am", "force-stop", package)
    with tempfile.TemporaryDirectory() as temp:
        directory = Path(temp)
        original = transfer.snapshot(directory)
        with closing(sqlite3.connect(original)) as db:
            assert db.execute("PRAGMA user_version").fetchone() == (1,)
            db.execute("INSERT INTO events VALUES(1,'Полив',20000,600,-1,0,0,-1)")
            db.execute("INSERT INTO progress VALUES(1,20000,1,3)")
            db.commit()
        transfer.app_shell("cd databases && rm -f reminders.db-wal reminders.db-shm reminders.db-journal "
                           "&& cat > reminders.db", data=original.read_bytes())
        tool = [sys.executable, transfer.__file__]
        saved = str(directory / "saved.sqlite")
        subprocess.run(tool + ["backup", saved], check=True)
        adb("uninstall", package)
        adb("install", "-g", new_apk)
        subprocess.run(tool + ["restore", saved], check=True)
        second = subprocess.run(tool + ["restore", saved], stderr=subprocess.PIPE)
        assert second.returncode != 0 and "уже есть данные" in second.stderr.decode()
        adb("shell", "am", "force-stop", package)
        migrated = directory / "migrated"
        migrated.mkdir()
        with closing(sqlite3.connect(transfer.snapshot(migrated))) as db:
            assert transfer.inspect(db) == (3, 1, 1)
            assert db.execute("SELECT title,last_day,meal,note FROM events").fetchone() == ("Полив", None, 0, "")
            assert db.execute("SELECT day,done,sent FROM progress").fetchone() == (20000, 1, 3)
    adb("uninstall", package)
    print("Verified 1.0 backup, signed update install, restore and per-date completion.")
    check_in_place(previous_apk, sync_apk, new_apk)


if __name__ == "__main__":
    main(*sys.argv[1:])
