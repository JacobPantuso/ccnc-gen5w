"""Generate the HMG-API variant from the standalone app manifest."""
import sys
import xml.etree.ElementTree as ET

NS = 'http://schemas.android.com/apk/res/android'
A = '{' + NS + '}'
ET.register_namespace('android', NS)


def generate(source, destination):
    tree = ET.parse(source)
    root = tree.getroot()
    package = root.attrib['package']
    app = root.find('application')
    if package in ('dev.ccnc.home', 'dev.ccnc.profile'):
        # The HMG build uses the factory camera and does not install ccNC Camera.
        for item in list(root):
            if item.tag in ('permission', 'uses-permission') and item.get(A + 'name') == 'dev.ccnc.permission.CAMERA':
                root.remove(item)
        if package == 'dev.ccnc.home':
            for tag, name in (('service', '.VolumeBarAlive'), ('receiver', '.SplitRestoreReceiver')):
                ET.SubElement(app, tag, {A + 'name': name, A + 'exported': 'false'})
    elif package == 'dev.ccnc.settings':
        # HMG-API handles conditioning. The standalone service is excluded by javac.
        for service in app.findall('service'):
            if service.get(A + 'name') == '.ConditioningService':
                app.remove(service)
    elif package == 'dev.ccnc.automation':
        wake, = [r for r in app.findall('receiver') if r.get(A + 'name') == '.Runner$Wake']
        wake.set(A + 'exported', 'false')
    else:
        raise ValueError('No HMG manifest changes for ' + package)
    tree.write(destination, encoding='utf-8', xml_declaration=True)


if __name__ == '__main__':
    generate(*sys.argv[1:])
