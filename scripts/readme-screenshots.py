"""Capture README images from synthetic data on the dedicated review emulator only.

Install the debug APK, then run design-check.py first to seed the demo ledger.
No personal emulator, imported files, or financial records are used.
"""

import importlib.util
from pathlib import Path
import shutil

spec = importlib.util.spec_from_file_location('design', Path(__file__).with_name('design-check.py'))
design = importlib.util.module_from_spec(spec)
spec.loader.exec_module(design)
adb = design.adb
root = design.ROOT
out = root / 'docs/screenshots'


def start(night):
    adb('shell', 'am', 'force-stop', design.PACKAGE)
    for name, xml in [
        ('appearance', f'<map><boolean name="night" value="{str(night).lower()}" /></map>'),
        ('cash_flow', '<map><set name="savings_accounts"><string>Rainy day savings</string></set></map>'),
    ]:
        local = design.OUT / f'{name}.xml'
        local.write_text(xml, encoding='utf-8')
        adb('push', str(local), f'/data/local/tmp/demo-{name}.xml')
        adb('shell', 'run-as', design.PACKAGE, 'mkdir', '-p', 'shared_prefs')
        adb('shell', 'run-as', design.PACKAGE, 'cp', f'/data/local/tmp/demo-{name}.xml', f'shared_prefs/{name}.xml')
    adb('shell', 'am', 'start', '-W', '-n', f'{design.PACKAGE}/.MainActivity')


def capture(name):
    tree = design.capture(f'readme-{name}')
    shutil.copyfile(design.OUT / f'readme-{name}.png', out / f'{name}.png')
    return tree


def open_row(label):
    for _ in range(5):
        tree = design.capture('readme-navigation')
        if any(n.get('text') == label for n in tree.iter('node')):
            design.tap_label(tree, label)
            return
        adb('shell', 'input', 'swipe', '540', '1750', '540', '650', '400')
    raise RuntimeError(f'Missing screen entry: {label}')


def main():
    if adb('emu', 'avd', 'name').decode().splitlines()[0].strip() != 'Pocket_Budget_Design_Review':
        raise RuntimeError('Only the dedicated synthetic review emulator is permitted.')
    out.mkdir(parents=True, exist_ok=True)
    adb('shell', 'wm', 'size', '1080x2400')
    adb('shell', 'wm', 'density', '420')
    try:
        start(False)
        tree = capture('overview')
        for label, name in [('Budget', 'budget'), ('Activity', 'activity')]:
            design.tap_label(tree, label)
            tree = capture(name)
        design.tap_label(tree, 'Overview')
        open_row('Net worth')
        capture('net-worth')
        adb('shell', 'input', 'keyevent', '4')
        open_row('Spending & saving')
        # Show the complete chart, below its summary and savings controls.
        for _ in range(5):
            tree = design.capture('readme-flow-position')
            heading = next((n for n in tree.iter('node') if n.get('text') == 'Flow of money'), None)
            if heading is not None:
                top = int(heading.get('bounds').split('][')[0].strip('[').split(',')[1])
                if top < 500:
                    break
                distance = min(1100, top - 300)
            else:
                distance = 1000
            adb('shell', 'input', 'swipe', '540', '1750', '540', str(1750 - distance), '600')
        capture('spending-saving')
        start(True)
        capture('night-overview')
    finally:
        adb('shell', 'wm', 'size', 'reset')
        adb('shell', 'wm', 'density', 'reset')


if __name__ == '__main__':
    main()
