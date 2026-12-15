"""USB-only BrainRing owner console. Requires pyserial."""
import getpass
import re
import time

def command(port, text):
    port.reset_input_buffer()
    port.write(('\n'+text+'\n').encode('ascii'))
    end=time.monotonic()+6
    while time.monotonic()<end:
        line=port.readline().decode('ascii','ignore').strip()
        if line.startswith('BR-PIN '):
            return line[7:]
    raise RuntimeError('Нет ответа. Проверьте прошивку и USB, завершите вопрос или обновление.')

def main():
    import serial
    from serial.tools.list_ports import comports
    ports=list(comports())
    for p in ports:
        print(p.device, p.description)
    name=input('USB-порт лампы (например COM5) > ').strip()
    with serial.Serial(name,115200,timeout=.3) as port:
        time.sleep(2)
        mode=input('1 — показать PIN, 2 — сменить PIN и отозвать все доступы > ').strip()
        if mode=='1':
            result=command(port,'BR-PIN?')
            if re.fullmatch('[0-9]{6}',result):
                print('PIN лампы',result)
                return
        elif mode=='2':
            pin=getpass.getpass('Новый PIN из шести цифр, первая от 1 до 9 > ')
            if not re.fullmatch('[1-9][0-9]{5}',pin) or len(set(pin))==1 or pin=='123456':
                raise ValueError('Выберите другой шестизначный PIN.')
            if pin!=getpass.getpass('Повторите PIN > '):
                raise ValueError('Коды не совпадают.')
            result=command(port,'BR-PIN '+pin)
        else:
            return
        if result=='REBOOT':
            print('Перезапустите лампу. Удалите старое сопряжение в Bluetooth и подключитесь заново.')
        else:
            raise RuntimeError('Лампа отклонила запрос. Проверьте PIN и память устройства.')

if __name__=='__main__':
    try:
        main()
    except (OSError,RuntimeError,ValueError,ImportError) as error:
        raise SystemExit(str(error))
