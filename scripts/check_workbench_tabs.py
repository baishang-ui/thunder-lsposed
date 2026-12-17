"""检查简体中文环境下的独立 App 三栏导航，不修改模块配置。"""

import re
import subprocess
import xml.etree.ElementTree as ET


PACKAGE = 'io.github.baishangui.thunder'
TABS = {'主页', '调节', '设置'}
TAGLINE = '为 ColorOS 17 定制系统界面'
ENABLE = '启用 thunder'


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=20)


def snapshot():
    dump = adb('exec-out', 'uiautomator', 'dump', '/dev/tty')
    end = b'</hierarchy>'
    root = ET.fromstring(dump[dump.index(b'<?xml'):dump.index(end) + len(end)])
    return root.findall(f'.//node[@package="{PACKAGE}"]')


def expect(nodes, *, visible, absent):
    labels = {label for node in nodes for label in (node.get('text'), node.get('content-desc'))}
    assert visible <= labels, f'缺少控件：{visible - labels}'
    assert not absent & labels, f'出现意外控件：{absent & labels}'


def bounds(node):
    return tuple(map(int, re.findall(r'\d+', node.get('bounds'))))


def tap(nodes, label):
    matches = [bounds(node) for node in nodes if label in (node.get('text'), node.get('content-desc'))]
    left, top, right, bottom = max(matches, key=lambda rect: rect[3])
    adb('shell', 'input', 'tap', str((left + right) // 2), str((top + bottom) // 2))
    return snapshot()


def check():
    adb('shell', 'am', 'start', '-S', '-W', '-n', f'{PACKAGE}/.MainActivity')
    nodes = snapshot()
    expect(nodes, visible=TABS | {TAGLINE}, absent={ENABLE, '控制中心', '界面外观', '应用与模块'})

    nodes = tap(nodes, '调节')
    expect(nodes, visible=TABS | {ENABLE, '控制中心'}, absent={TAGLINE, '界面外观'})
    nodes = tap(nodes, '控制中心')
    expect(nodes, visible={'背景与饱和度'}, absent=TABS)
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    nodes = snapshot()
    expect(nodes, visible=TABS | {ENABLE}, absent={TAGLINE, '界面外观'})

    nodes = tap(nodes, '设置')
    expect(nodes, visible=TABS | {'界面外观', '配置管理', '运行报告'}, absent={ENABLE, TAGLINE})
    nodes = tap(nodes, '界面外观')
    expect(nodes, visible={'主题模式'}, absent=TABS)
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    nodes = snapshot()
    expect(nodes, visible=TABS | {'配置管理'}, absent={ENABLE, TAGLINE})

    nodes = tap(nodes, '主页')
    expect(nodes, visible=TABS | {TAGLINE}, absent={ENABLE, '控制中心', '界面外观'})
    print('主页、调节、设置及详情返回检查通过')


if __name__ == '__main__':
    check()
