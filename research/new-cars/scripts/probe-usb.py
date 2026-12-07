#!/usr/bin/env python3
"""Enumerate USB devices: VID:PID, strings, class, interfaces, endpoints.

Usage: <venv-with-pyusb>/bin/python probe-usb.py [vid] [pid]
With vid/pid filters (hex), dumps full descriptors + endpoint details for matches.
"""
import sys
import usb.core
import usb.util

filter_vid = int(sys.argv[1], 16) if len(sys.argv) > 1 else None
filter_pid = int(sys.argv[2], 16) if len(sys.argv) > 2 else None

def s(dev, idx):
    if not idx:
        return ""
    try:
        return usb.util.get_string(dev, idx)
    except Exception:
        return f"<str{idx}?>"

for bus in usb.core.find(find_all=True):
    vid, pid = bus.idVendor, bus.idProduct
    if filter_vid is not None and vid != filter_vid:
        continue
    if filter_pid is not None and pid != filter_pid:
        continue
    man, prod = s(bus, bus.iManufacturer), s(bus, bus.iProduct)
    print(f"USB {vid:04x}:{pid:04x}  class={bus.bDeviceClass:02x}  {man} | {prod}  ser={s(bus, bus.iSerialNumber)!r}")
    try:
        cfg = bus.active_configuration() if bus.get_active_configuration() else bus[0]
    except Exception:
        cfg = None
    if cfg is None:
        continue
    for intf in cfg:
        print(f"  intf {intf.bInterfaceNumber}: class={intf.bInterfaceClass:02x}/{intf.bInterfaceSubClass:02x}/{intf.bInterfaceProtocol:02x} {s(bus, intf.iInterface)!r}")
        for ep in intf:
            kind = "IN" if usb.util.endpoint_direction(ep.bEndpointAddress) == usb.util.ENDPOINT_IN else "OUT"
            t = usb.util.endpoint_type(ep.bmAttributes)
            tname = {usb.util.ENDPOINT_TYPE_CONTROL: "ctl", usb.util.ENDPOINT_TYPE_ISOCHRONOUS: "iso",
                     usb.util.ENDPOINT_TYPE_BULK: "bulk", usb.util.ENDPOINT_TYPE_INTERRUPT: "intr"}.get(t, str(t))
            print(f"    ep {ep.bEndpointAddress:02x} {kind} {tname} maxpacketsize={ep.wMaxPacketSize}")
    if filter_vid is not None:
        print("  --- full device descriptor ---")
        print(f"  bLength={bus.bLength} bDescriptorType={bus.bDescriptorType} bcdUSB={bus.bcdUSB:04x} "
              f"bDeviceClass={bus.bDeviceClass:02x} bDeviceSubClass={bus.bDeviceSubClass:02x} "
              f"bDeviceProtocol={bus.bDeviceProtocol:02x} bMaxPacketSize0={bus.bMaxPacketSize0} "
              f"idVendor={vid:04x} idProduct={pid:04x} bcdDevice={bus.bcdDevice:04x} "
              f"iManufacturer={bus.iManufacturer} iProduct={bus.iProduct} iSerialNumber={bus.iSerialNumber} "
              f"bNumConfigurations={bus.bNumConfigurations}")