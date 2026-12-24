/*
 * mixxxo-bridge - MIXXXO Wireless for the PC.
 *
 * Gives the PC a MIDI device called "MIXXXO Wireless" (an ALSA sequencer
 * port, which Mixxx lists like any other MIDI device) and connects it over the
 * network to the MIXXXO app on the phone, for example over the phone's
 * hotspot. MIDI from the phone (knobs, faders, buttons) comes out of the port,
 * MIDI that Mixxx sends to the port (LEDs) goes back to the phone.
 *
 * The phone finds the PC by itself: it broadcasts a hello on the network, and
 * this program answers. Written by Claudinho (Claude Code).
 *
 * Network protocol (UDP, PC port 21928), every packet starts with "MXO1" + a type byte:
 *   'H' hello / keep-alive, phone -> PC:  session(u32) + phone name
 *   'A' answer, PC -> phone:              session(u32) + PC name
 *   'M' MIDI, both ways:                  session(u32) + seq(u32) + MIDI bytes
 *   'B' bye, phone -> PC
 * All numbers big-endian. The phone sends every MIDI packet twice, so one
 * lost Wi-Fi packet loses nothing; the sequence number removes the copies.
 *
 * Build:  cc -O2 -Wall -o mixxxo-bridge mixxxo-bridge.c -lasound
 */
#include <alsa/asoundlib.h>
#include <arpa/inet.h>
#include <errno.h>
#include <netinet/in.h>
#include <netinet/ip.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#define DEFAULT_PORT 21928
#define DEFAULT_NAME "MIXXXO Wireless"
#define PHONE_TIMEOUT_S 5

static volatile sig_atomic_t g_stop;

typedef struct {
    snd_seq_t* seq;
    int seq_port;
    snd_midi_event_t* enc;   /* bytes from the phone -> sequencer events */
    snd_midi_event_t* dec;   /* sequencer events from Mixxx -> bytes */
    int sock;
    char pc_name[64];
    uint32_t my_session;
    uint32_t tx_seq;
    /* the phone */
    int have_phone;
    struct sockaddr_in phone;
    char phone_name[64];
    uint32_t phone_session;
    time_t last_seen;
    /* duplicate filter: highest seq seen and a bitmap of the 64 before it */
    int have_seq;
    uint32_t max_seq;
    uint64_t window;
    int verbose;
} Bridge;

static void on_signal(int sig) {
    (void)sig;
    g_stop = 1;
}

static void logf_(const char* fmt, ...) {
    char ts[32];
    time_t now = time(NULL);
    strftime(ts, sizeof ts, "%H:%M:%S", localtime(&now));
    printf("%s ", ts);
    va_list ap;
    va_start(ap, fmt);
    vprintf(fmt, ap);
    va_end(ap);
    printf("\n");
    fflush(stdout);
}

static uint32_t be32(const uint8_t* p) {
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 8) | p[3];
}

static void put_be32(uint8_t* p, uint32_t v) {
    p[0] = (uint8_t)(v >> 24);
    p[1] = (uint8_t)(v >> 16);
    p[2] = (uint8_t)(v >> 8);
    p[3] = (uint8_t)v;
}

/* 1 = new packet, 0 = copy we already had */
static int seq_is_new(Bridge* b, uint32_t s) {
    if (!b->have_seq) {
        b->have_seq = 1;
        b->max_seq = s;
        b->window = 1;
        return 1;
    }
    if (s > b->max_seq) {
        const uint32_t shift = s - b->max_seq;
        b->window = shift >= 64 ? 1 : (b->window << shift) | 1;
        b->max_seq = s;
        return 1;
    }
    const uint32_t d = b->max_seq - s;
    if (d >= 64) {
        return 0;   /* far too old */
    }
    if (b->window & ((uint64_t)1 << d)) {
        return 0;
    }
    b->window |= (uint64_t)1 << d;
    return 1;
}

static void send_packet(Bridge* b, char type, const uint8_t* payload, size_t n) {
    if (!b->have_phone) {
        return;
    }
    uint8_t pkt[512];
    if (n + 9 > sizeof pkt) {
        return;
    }
    memcpy(pkt, "MXO1", 4);
    pkt[4] = (uint8_t)type;
    put_be32(pkt + 5, b->my_session);
    memcpy(pkt + 9, payload, n);
    sendto(b->sock, pkt, n + 9, 0, (const struct sockaddr*)&b->phone, sizeof b->phone);
}

static void set_phone(Bridge* b, const struct sockaddr_in* from, uint32_t session, const char* name) {
    const int same = b->have_phone && b->phone.sin_addr.s_addr == from->sin_addr.s_addr &&
            b->phone.sin_port == from->sin_port && b->phone_session == session;
    if (!same) {
        b->phone = *from;
        b->phone_session = session;
        b->have_seq = 0;
        if (name) {
            snprintf(b->phone_name, sizeof b->phone_name, "%s", name);
        }
        logf_("phone connected: %s (%s)", b->phone_name[0] ? b->phone_name : "?", inet_ntoa(from->sin_addr));
    }
    b->have_phone = 1;
    b->last_seen = time(NULL);
}

static void midi_to_seq(Bridge* b, const uint8_t* bytes, size_t n) {
    snd_seq_event_t ev;
    snd_seq_ev_clear(&ev);
    for (size_t i = 0; i < n; ++i) {
        if (snd_midi_event_encode_byte(b->enc, bytes[i], &ev) == 1) {
            snd_seq_ev_set_source(&ev, b->seq_port);
            snd_seq_ev_set_subs(&ev);
            snd_seq_ev_set_direct(&ev);
            snd_seq_event_output_direct(b->seq, &ev);
            if (b->verbose) {
                if (ev.type == SND_SEQ_EVENT_CONTROLLER) {
                    logf_("phone -> Mixxx  CC %02X = %d", ev.data.control.param, ev.data.control.value);
                } else if (ev.type == SND_SEQ_EVENT_NOTEON || ev.type == SND_SEQ_EVENT_NOTEOFF) {
                    logf_("phone -> Mixxx  note %02X %s", ev.data.note.note,
                            ev.type == SND_SEQ_EVENT_NOTEON && ev.data.note.velocity ? "on" : "off");
                }
            }
            snd_seq_ev_clear(&ev);
        }
    }
}

static void handle_packet(Bridge* b, const uint8_t* p, size_t n, const struct sockaddr_in* from) {
    if (n < 9 || memcmp(p, "MXO1", 4) != 0) {
        return;
    }
    const char type = (char)p[4];
    const uint32_t session = be32(p + 5);
    if (type == 'H') {
        char name[64] = {0};
        const size_t len = n - 9 < sizeof name - 1 ? n - 9 : sizeof name - 1;
        memcpy(name, p + 9, len);
        set_phone(b, from, session, name);
        send_packet(b, 'A', (const uint8_t*)b->pc_name, strlen(b->pc_name));
    } else if (type == 'M' && n >= 13) {
        set_phone(b, from, session, NULL);
        if (seq_is_new(b, be32(p + 9))) {
            midi_to_seq(b, p + 13, n - 13);
        }
    } else if (type == 'B') {
        if (b->have_phone && b->phone.sin_addr.s_addr == from->sin_addr.s_addr) {
            logf_("phone left: %s", b->phone_name);
            b->have_phone = 0;
        }
    }
}

/* Everything Mixxx sent since the last call goes to the phone in as few packets
 * as possible (all waiting messages in one), each packet twice with the same
 * number: the phone drops the copy, so one lost packet loses nothing (library
 * moves are relative, losing one would put the phone's list out of step). */
#define BATCH_MAX 480

static void flush_to_phone(Bridge* b, uint8_t* payload, size_t* n) {
    if (*n > 4 && b->have_phone) {
        put_be32(payload, ++b->tx_seq);
        send_packet(b, 'M', payload, *n);
        send_packet(b, 'M', payload, *n);
    }
    *n = 4;
}

static void seq_to_phone(Bridge* b) {
    snd_seq_event_t* ev = NULL;
    uint8_t payload[4 + BATCH_MAX];
    size_t n = 4;
    int rc;
    while ((rc = snd_seq_event_input(b->seq, &ev)) >= 0 || rc == -ENOSPC) {
        if (rc == -ENOSPC || !ev) {
            continue;
        }
        uint8_t midi[16];
        const long len = snd_midi_event_decode(b->dec, midi, sizeof midi, ev);
        if (len <= 0 || !b->have_phone) {
            continue;   /* not a MIDI message (e.g. someone connected), or no phone */
        }
        if (n + (size_t)len > sizeof payload) {
            flush_to_phone(b, payload, &n);
        }
        memcpy(payload + n, midi, (size_t)len);
        n += (size_t)len;
    }
    flush_to_phone(b, payload, &n);
}

static void usage(const char* argv0) {
    fprintf(stderr,
            "usage: %s [--port N] [--name NAME] [--verbose]\n"
            "  Offers the MIDI device NAME (default \"" DEFAULT_NAME "\") and connects it to\n"
            "  the MIXXXO app on a phone in the same network (UDP port, default %d).\n",
            argv0, DEFAULT_PORT);
}

int main(int argc, char** argv) {
    int udp_port = DEFAULT_PORT;
    const char* name = DEFAULT_NAME;
    Bridge b;
    memset(&b, 0, sizeof b);
    for (int i = 1; i < argc; ++i) {
        if (!strcmp(argv[i], "--port") && i + 1 < argc) {
            udp_port = atoi(argv[++i]);
        } else if (!strcmp(argv[i], "--name") && i + 1 < argc) {
            name = argv[++i];
        } else if (!strcmp(argv[i], "--verbose")) {
            b.verbose = 1;
        } else {
            usage(argv[0]);
            return 2;
        }
    }
    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    gethostname(b.pc_name, sizeof b.pc_name - 1);
    srand((unsigned)time(NULL) ^ (unsigned)getpid());
    b.my_session = ((uint32_t)rand() << 16) ^ (uint32_t)rand();

    /* the MIDI device */
    if (snd_seq_open(&b.seq, "default", SND_SEQ_OPEN_DUPLEX, SND_SEQ_NONBLOCK) < 0) {
        fprintf(stderr, "cannot open the ALSA sequencer\n");
        return 1;
    }
    snd_seq_set_client_name(b.seq, name);
    b.seq_port = snd_seq_create_simple_port(b.seq, name,
            SND_SEQ_PORT_CAP_READ | SND_SEQ_PORT_CAP_SUBS_READ | SND_SEQ_PORT_CAP_WRITE | SND_SEQ_PORT_CAP_SUBS_WRITE,
            SND_SEQ_PORT_TYPE_MIDI_GENERIC | SND_SEQ_PORT_TYPE_APPLICATION);
    if (b.seq_port < 0 || snd_midi_event_new(256, &b.enc) < 0 || snd_midi_event_new(256, &b.dec) < 0) {
        fprintf(stderr, "cannot create the MIDI port\n");
        return 1;
    }
    snd_midi_event_no_status(b.dec, 1);   /* always full messages to the phone */

    /* the network */
    b.sock = socket(AF_INET, SOCK_DGRAM, 0);
    const int one = 1;
    setsockopt(b.sock, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);
    /* DSCP EF: Wi-Fi (WMM) puts these packets in the voice queue, sent first */
    const int tos = 0xB8;
    setsockopt(b.sock, IPPROTO_IP, IP_TOS, &tos, sizeof tos);
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof addr);
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = htons((uint16_t)udp_port);
    if (b.sock < 0 || bind(b.sock, (struct sockaddr*)&addr, sizeof addr) < 0) {
        fprintf(stderr, "cannot listen on UDP port %d: %s\n", udp_port, strerror(errno));
        return 1;
    }

    const int nseq = snd_seq_poll_descriptors_count(b.seq, POLLIN);
    struct pollfd* fds = calloc((size_t)nseq + 1, sizeof *fds);
    fds[0].fd = b.sock;
    fds[0].events = POLLIN;
    snd_seq_poll_descriptors(b.seq, fds + 1, (unsigned)nseq, POLLIN);
    logf_("MIDI device \"%s\" ready (ALSA client %d), waiting for the phone on UDP port %d",
            name, snd_seq_client_id(b.seq), udp_port);

    while (!g_stop) {
        if (poll(fds, (nfds_t)nseq + 1, 1000) < 0 && errno != EINTR) {
            break;
        }
        if (fds[0].revents & POLLIN) {
            uint8_t buf[1500];
            struct sockaddr_in from;
            socklen_t fl = sizeof from;
            const ssize_t n = recvfrom(b.sock, buf, sizeof buf, MSG_DONTWAIT, (struct sockaddr*)&from, &fl);
            if (n > 0) {
                handle_packet(&b, buf, (size_t)n, &from);
            }
        }
        seq_to_phone(&b);
        if (b.have_phone && time(NULL) - b.last_seen > PHONE_TIMEOUT_S) {
            logf_("phone gone: %s", b.phone_name);
            b.have_phone = 0;
        }
    }
    logf_("stopping");
    free(fds);
    close(b.sock);
    snd_midi_event_free(b.enc);
    snd_midi_event_free(b.dec);
    snd_seq_close(b.seq);
    return 0;
}
