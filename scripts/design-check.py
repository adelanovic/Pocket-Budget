"""Capture the native UI using synthetic data in a dedicated review emulator.

Never targets the user's normal emulator or phone. Start the Pocket_Budget_Design_Review
AVD on port 5582 and install a debug APK before running. Screenshots go to artifacts/.
"""

import os
import datetime
from pathlib import Path
import sqlite3
import subprocess
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
ADB = Path(os.environ['LOCALAPPDATA']) / 'PocketBudgetTools/sdk/platform-tools/adb.exe'
SERIAL = 'emulator-5582'
PACKAGE = 'com.pocketbudget.local'
OUT = ROOT / 'artifacts/design'


def adb(*args):
    return subprocess.run([str(ADB), '-s', SERIAL, *args], check=True, capture_output=True).stdout


def capture(name):
    time.sleep(0.7)
    adb('shell', 'uiautomator', 'dump', '/sdcard/window.xml')
    xml = adb('shell', 'cat', '/sdcard/window.xml')
    (OUT / f'{name}.xml').write_bytes(xml)
    (OUT / f'{name}.png').write_bytes(adb('exec-out', 'screencap', '-p'))
    return ET.fromstring(xml)


def tap_label(root, label):
    matches = [node for node in root.iter('node') if node.get('text') == label]
    if not matches:
        raise RuntimeError(f'No UI control found: {label}')
    # Navigation is at the bottom, below any screen title with the same name.
    node = matches[-1]
    bounds = node.get('bounds').replace('][', ',').strip('[]').split(',')
    x1, y1, x2, y2 = map(int, bounds)
    adb('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))


def main():
    name = adb('emu', 'avd', 'name').decode().splitlines()[0].strip()
    if name != 'Pocket_Budget_Design_Review':
        raise RuntimeError('Refusing to alter any device other than the dedicated design-review AVD.')
    OUT.mkdir(parents=True, exist_ok=True)
    adb('shell', 'am', 'start', '-W', '-n', f'{PACKAGE}/.MainActivity')
    adb('shell', 'am', 'force-stop', PACKAGE)
    # Copy its fresh schema before inserting demo records. This is the separate review AVD.
    raw = adb('exec-out', 'run-as', PACKAGE, 'cat', 'databases/pocket-budget.db')
    demo = OUT / 'synthetic-review.db'
    demo.write_bytes(raw)
    with sqlite3.connect(demo) as db:
        db.execute('DELETE FROM entries')
        db.execute('DELETE FROM allocations')
        db.execute('DELETE FROM accounts')
        db.execute('DELETE FROM wealth_values')
        db.execute('DELETE FROM wealth_items')
        for name, subtype in [('Everyday checking', 'checking'),
                              ('Rainy day savings', 'savings'), ('Travel card', 'credit_card')]:
            db.execute('INSERT INTO accounts(name,subtype) VALUES (?,?)', (name, subtype))
        month = time.strftime('%Y-%m')
        rows = [
            ('opening', '01', 'Everyday checking', None, 'Opening balance', 384250),
            ('saving', '01', 'Rainy day savings', None, 'Opening balance', 1250000),
            ('card', '01', 'Travel card', None, 'Opening balance', -21540),
            ('pay', '02', 'Everyday checking', None, 'Monthly paycheck', 325000),
            ('market', '03', 'Everyday checking', 'Groceries', 'Sunday Market', -8642),
            ('train', '04', 'Everyday checking', 'Transport', 'Metro Transit', -2750),
            ('coffee', '05', 'Everyday checking', 'Personal', 'Daybreak Coffee', -650),
        ]
        for id_, day, account, category, payee, amount in rows:
            db.execute('INSERT INTO entries(id,date,account,category,payee,memo,amount,cleared,transfer) VALUES (?,?,?,?,?,?,?,?,?)',
                       (id_, f'{month}-{day}', account, category, payee, '', amount, 1, ''))
        for id_, account, amount in [('save-out', 'Everyday checking', -50000),
                                     ('save-in', 'Rainy day savings', 50000)]:
            db.execute('INSERT INTO entries(id,date,account,category,payee,memo,amount,cleared,transfer) VALUES (?,?,?,?,?,?,?,?,?)',
                       (id_, f'{month}-05', account, None, 'Savings transfer', '', amount, 1, 'demo-saving'))
        for id_, category, memo, amount in [('split-1', 'Groceries', 'Food', -6420),
                                            ('split-2', 'Personal', 'Towels', -1880)]:
            db.execute('INSERT INTO entries(id,date,account,category,payee,memo,amount,cleared,transfer,split)'
                       ' VALUES (?,?,?,?,?,?,?,?,?,?)',
                       (id_, f'{month}-05', 'Everyday checking', category, 'Warehouse Club', memo,
                        amount, 0, '', 'demo-split'))
        db.execute('DELETE FROM recurring')
        next_month = (datetime.date.today().replace(day=1) + datetime.timedelta(days=32)).replace(day=1)
        soon = datetime.date.today() + datetime.timedelta(days=3)
        for id_, account, category, payee, amount, every, start in [
                ('rent', 'Everyday checking', 'Housing', 'Rent', -180000, 'month', next_month.isoformat()),
                ('stream', 'Travel card', 'Personal', 'Streaming service', -1599, 'month', soon.isoformat()),
                ('paycheck', 'Everyday checking', '', 'Paycheck', 162500, '2weeks', soon.isoformat())]:
            db.execute('INSERT INTO recurring VALUES (?,?,?,?,?,?,?,?,?)',
                       (id_, account, category, payee, '', amount, every, start, 0))
        for category, amount in [('Housing', 180000), ('Groceries', 45000),
                                 ('Transport', 15000), ('Bills', 24000), ('Personal', 20000)]:
            db.execute('INSERT INTO allocations VALUES (?,?,?)', (month, category, amount))
        for id_, name, kind in [('home', 'Maple Street home', 'property'),
                                ('fund', 'Retirement portfolio', 'investment'),
                                ('loan', 'Student loan', 'debt')]:
            db.execute('INSERT INTO wealth_items VALUES (?,?,?)', (id_, name, kind))
        today = datetime.date.today()
        for i in range(6):
            serial_month = today.year * 12 + today.month - 1 - (5-i)
            day = f'{serial_month//12:04d}-{serial_month%12+1:02d}-01'
            for id_, value, loan in [('home', 42500000+i*300000, 29000000-i*50000),
                                     ('fund', 6000000+i*225000, 0),
                                     ('loan', 1800000-i*30000, 0)]:
                db.execute('INSERT INTO wealth_values VALUES (?,?,?,?,?)',
                           (id_, day, value, loan, 'Synthetic design-review record'))
    adb('push', str(demo), '/data/local/tmp/pocket-budget-design.db')
    adb('shell', 'run-as', PACKAGE, 'cp', '/data/local/tmp/pocket-budget-design.db',
        'databases/pocket-budget.db')
    adb('shell', 'am', 'start', '-W', '-n', f'{PACKAGE}/.MainActivity')
    root = capture('01-overview')
    for label, name in [('Budget', '02-budget'), ('Activity', '03-activity'), ('Files', '04-files')]:
        tap_label(root, label)
        root = capture(name)
    tap_label(root, 'Overview')
    root = capture('05-overview-return')
    for _ in range(4):
        if any(node.get('text') == 'Net worth' for node in root.iter('node')):
            break
        adb('shell', 'input', 'swipe', '540', '1800', '540', '700', '400')
        root = capture('05-overview-return')
    tap_label(root, 'Net worth')
    capture('06-net-worth')
    adb('shell', 'input', 'swipe', '540', '1900', '540', '700', '400')
    capture('07-wealth-breakdown')
    print(f'Captured native screens with synthetic data in {OUT}')


if __name__ == '__main__':
    main()
