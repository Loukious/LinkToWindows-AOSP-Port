#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input-event-codes.h>
#include <linux/uinput.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/file.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define PACKET_MAGIC 0x4c32574bU
#define PACKET_SIZE 12
#define LOCK_PATH "/data/local/tmp/l2w-virtual-keyboard.lock"

static volatile sig_atomic_t running = 1;

static void handle_signal(int signal_number) {
    (void)signal_number;
    running = 0;
}

static int emit_event(int fd, uint16_t type, uint16_t code, int32_t value) {
    struct input_event event;

    memset(&event, 0, sizeof(event));
    event.type = type;
    event.code = code;
    event.value = value;
    return write(fd, &event, sizeof(event)) == (ssize_t)sizeof(event) ? 0 : -1;
}

static int create_keyboard(void) {
    struct uinput_setup setup;
    int fd;
    int code;

    fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) {
        fprintf(stderr, "open /dev/uinput failed: %s\n", strerror(errno));
        return -1;
    }

    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0
            || ioctl(fd, UI_SET_EVBIT, EV_SYN) < 0
            || ioctl(fd, UI_SET_EVBIT, EV_REP) < 0) {
        fprintf(stderr, "uinput event setup failed: %s\n", strerror(errno));
        close(fd);
        return -1;
    }

    /*
     * Linux keyboard scan codes occupy the range below BTN_MISC. Advertising
     * that complete range keeps the device a keyboard, while the A-Z keys make
     * Android classify it as a full alphabetic keyboard.
     */
    for (code = KEY_ESC; code < BTN_MISC; ++code) {
        if (ioctl(fd, UI_SET_KEYBIT, code) < 0) {
            fprintf(stderr, "uinput key setup failed at %d: %s\n",
                    code, strerror(errno));
            close(fd);
            return -1;
        }
    }

    memset(&setup, 0, sizeof(setup));
    snprintf(setup.name, UINPUT_MAX_NAME_SIZE, "Link to Windows Keyboard");
    setup.id.bustype = BUS_USB;
    setup.id.vendor = 0x045e;
    setup.id.product = 0x0b13;
    setup.id.version = 1;

    if (ioctl(fd, UI_DEV_SETUP, &setup) < 0 || ioctl(fd, UI_DEV_CREATE) < 0) {
        fprintf(stderr, "uinput device creation failed: %s\n", strerror(errno));
        close(fd);
        return -1;
    }

    return fd;
}

static void touch_ready_file(const char *ready_path) {
    int fd = open(ready_path, O_CREAT | O_WRONLY | O_CLOEXEC, 0600);
    if (fd >= 0) {
        close(fd);
        utimensat(AT_FDCWD, ready_path, NULL, 0);
    }
}

static int read_packet(
        int fd,
        uint8_t packet[PACKET_SIZE],
        const char *ready_path) {
    size_t offset = 0;
    unsigned int idle_ticks = 0;

    while (running && offset < PACKET_SIZE) {
        ssize_t count = read(fd, packet + offset, PACKET_SIZE - offset);
        if (count > 0) {
            offset += (size_t)count;
            continue;
        }
        if (count == 0) {
            if (++idle_ticks >= 500) {
                touch_ready_file(ready_path);
                idle_ticks = 0;
            }
            usleep(2000);
            continue;
        }
        if (errno == EINTR) {
            continue;
        }
        fprintf(stderr, "FIFO read failed: %s\n", strerror(errno));
        return -1;
    }
    return offset == PACKET_SIZE ? 1 : 0;
}

static uint32_t read_u32(const uint8_t *bytes) {
    uint32_t value;

    memcpy(&value, bytes, sizeof(value));
    return ntohl(value);
}

int main(int argc, char **argv) {
    const char *event_path;
    char ready_path[4096];
    uint8_t packet[PACKET_SIZE];
    int event_fd;
    int keyboard_fd;
    int lock_fd;

    if (argc != 2) {
        fprintf(stderr, "usage: %s <event-file-path>\n", argv[0]);
        return 2;
    }
    event_path = argv[1];
    if (snprintf(ready_path, sizeof(ready_path), "%s.ready", event_path)
            >= (int)sizeof(ready_path)) {
        fprintf(stderr, "event file path is too long\n");
        return 2;
    }

    lock_fd = open(LOCK_PATH, O_CREAT | O_RDWR | O_CLOEXEC, 0600);
    if (lock_fd < 0 || flock(lock_fd, LOCK_EX | LOCK_NB) < 0) {
        fprintf(stderr, "another keyboard service is already running\n");
        return 3;
    }

    signal(SIGINT, handle_signal);
    signal(SIGTERM, handle_signal);
    signal(SIGHUP, handle_signal);

    keyboard_fd = create_keyboard();
    if (keyboard_fd < 0) {
        return 4;
    }
    fprintf(stderr, "created Link to Windows alphabetic keyboard\n");
    touch_ready_file(ready_path);

    while (running) {
        event_fd = open(event_path, O_RDONLY | O_CLOEXEC);
        if (event_fd < 0) {
            if (errno != EINTR) {
                fprintf(stderr, "open event file failed: %s\n", strerror(errno));
                sleep(1);
            }
            continue;
        }
        if (lseek(event_fd, 0, SEEK_END) < 0) {
            fprintf(stderr, "seek event file failed: %s\n", strerror(errno));
            close(event_fd);
            sleep(1);
            continue;
        }

        while (running) {
            int result = read_packet(event_fd, packet, ready_path);
            uint32_t magic;
            uint32_t pressed;
            uint32_t scan_code;

            if (result <= 0) {
                break;
            }

            magic = read_u32(packet);
            pressed = read_u32(packet + 4);
            scan_code = read_u32(packet + 8);
            if (magic != PACKET_MAGIC || pressed > 1
                    || scan_code == 0 || scan_code >= KEY_MAX) {
                fprintf(stderr, "ignored invalid keyboard packet\n");
                continue;
            }

            if (emit_event(keyboard_fd, EV_KEY, (uint16_t)scan_code,
                    pressed ? 1 : 0) < 0
                    || emit_event(keyboard_fd, EV_SYN, SYN_REPORT, 0) < 0) {
                fprintf(stderr, "uinput event write failed: %s\n",
                        strerror(errno));
            }
        }
        close(event_fd);
    }

    unlink(ready_path);
    ioctl(keyboard_fd, UI_DEV_DESTROY);
    close(keyboard_fd);
    close(lock_fd);
    return 0;
}
