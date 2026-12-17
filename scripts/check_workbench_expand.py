"""在独立 App 的流体云页顶部运行，初始状态为全部收起。"""

import re
import subprocess
import time
import xml.etree.ElementTree as ET


def header(expanded):
    dump = subprocess.check_output(['adb', 'exec-out', 'uiautomator', 'dump', '/dev/tty'], timeout=15)
    root = ET.fromstring(dump[:dump.index(b'</hierarchy>') + len(b'</hierarchy>')])
    nodes = root.findall('.//node[@package="io.github.baishangui.thunder"]')
    assert any(node.get('text') == '流体云' for node in nodes), '请先打开流体云页'
    assert any(node.get('text') == '高度' for node in nodes) == expanded, '胶囊展开状态不符'
    row, = [node for node in nodes if node.get('clickable') == 'true'
            and node.find('.//node[@text="状态栏胶囊"]') is not None]
    left, top, right, bottom = map(int, re.findall(r'\d+', row.get('bounds')))
    return bottom - top, (left + right) // 2, (top + bottom) // 2


def check():
    height, center_x, center_y = header(False)
    heights = [height]
    for expanded in (True, False):
        subprocess.run(['adb', 'shell', 'input', 'tap', str(center_x), str(center_y)], check=True)
        time.sleep(0.8)
        height, center_x, center_y = header(expanded)
        heights.append(height)
    print('标题高度（收起、展开、再收起），px:', heights)
    assert max(heights) - min(heights) <= 1, '展开过程中标题行高度发生变化'


if __name__ == '__main__':
    check()
