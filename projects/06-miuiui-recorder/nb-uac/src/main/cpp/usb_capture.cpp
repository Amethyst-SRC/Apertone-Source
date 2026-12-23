// Uses the same Linux usbfs isochronous path as libusb, without a runtime library dependency.
#include <jni.h>
#include <linux/usbdevice_fs.h>
#include <sys/ioctl.h>
#include <poll.h>
#include <unistd.h>
#include <time.h>
#include <cerrno>
#include <cstring>
#include <cstdlib>
#include <cstdint>
#include <algorithm>
#include <atomic>
#include <condition_variable>
#include <deque>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace {
constexpr int PACKETS=16, TRANSFERS=12;
constexpr size_t QUEUE_LIMIT=8*1024*1024;
int64_t nowNs() { timespec ts{}; clock_gettime(CLOCK_BOOTTIME,&ts); return int64_t(ts.tv_sec)*1000000000+ts.tv_nsec; }
void fail(JNIEnv* env,const std::string& s) { env->ThrowNew(env->FindClass("java/io/IOException"),s.c_str()); }
struct Block { usbdevfs_urb* urb=nullptr; std::vector<uint8_t> bytes; bool submitted=false; };
struct Capture {
    int fd=-1, as=-1, ac=-1, selectedAlt=0;
    std::vector<int> claimed, detached;
    std::vector<Block> blocks;
    std::atomic<bool> stopping{false};
    std::thread thread;
    std::mutex mutex;
    std::condition_variable cv;
    struct Chunk {
        std::vector<uint8_t> data;
        int64_t startFrame;
        int64_t arrivalNs;
        int64_t validFrames;
    };
    std::deque<Chunk> queue;
    size_t queued=0;
    std::string error;
    std::atomic<int64_t> first{0}, errors{0}, silence{0}, received{0};
    std::atomic<int64_t> submitted{0},completed{0},failed{0},ok{0},empty{0},malformed{0},
        payload{0},delivered{0},firstPacket{0},lastValid{0},minSize{0},maxSize{0},highWater{0},
        overruns{0},readTimeouts{0},lastStatus{0},lastDelay{0},cancelled{0},remaining{0};
    int release[6]={0,0,0,0,0,0};
    // Optional test-only prefix before any concealment or queue copy. Never retain PCM.
    struct Prefix {
        int slot=0, channels=0, bits=0, frames=0, unequal=0;
        uint32_t digest=2166136261u;
        double sums[2]={0,0};
        std::atomic<bool> ready{false};
        void add(const uint8_t* src,int count,int frameBytes) {
            if(slot<2||slot>4||channels<1||channels>2||frameBytes!=slot*channels||bits<16||bits>8*slot)return;
            for(int i=0;i+frameBytes<=count && frames<8192;i+=frameBytes){
                uint32_t left=0;
                for(int ch=0;ch<channels;ch++){
                    uint32_t word=0;
                    for(int j=0;j<slot;j++){
                        uint8_t b=src[i+ch*slot+j];
                        digest=(digest^b)*16777619u;
                        word|=uint32_t(b)<<(8*j);
                    }
                    word>>=(8*slot-bits);
                    if(ch==0)left=word;else if(word!=left)unequal++;
                    const int64_t half=int64_t(1)<<(bits-1);
                    const double v=double(int64_t(word)>=half?int64_t(word)-2*half:int64_t(word))/half;
                    sums[ch]+=v*v;
                }
                frames++;
            }
            if(frames==8192)ready.store(true,std::memory_order_release);
        }
    } prefix;
    bool selectAlt(int alt) {
        // Reissuing SET_INTERFACE for the same alt can reset the just-programmed UAC1 rate.
        if(selectedAlt==alt)return true;
        usbdevfs_setinterface si{static_cast<unsigned>(as),static_cast<unsigned>(alt)};
        if(ioctl(fd,USBDEVFS_SETINTERFACE,&si)<0)return false;
        selectedAlt=alt;return true;
    }
    bool claim(int iface,bool allowDetach) {
        if(iface<0 || std::find(claimed.begin(),claimed.end(),iface)!=claimed.end()) return true;
        unsigned int number=static_cast<unsigned int>(iface);
        if(ioctl(fd,USBDEVFS_CLAIMINTERFACE,&number)<0) {
            if(!allowDetach || errno!=EBUSY) return false;
            usbdevfs_disconnect_claim dc{};
            dc.interface=number;
            dc.flags=USBDEVFS_DISCONNECT_CLAIM_IF_DRIVER;
            std::strncpy(dc.driver,"snd-usb-audio",sizeof(dc.driver)-1);
            if(ioctl(fd,USBDEVFS_DISCONNECT_CLAIM,&dc)<0) return false;
            detached.push_back(iface);
        }
        claimed.push_back(iface); return true;
    }
    void setError(const std::string& s) { std::lock_guard<std::mutex> lock(mutex); error=s; cv.notify_all(); }
    bool submit(Block& b) {
        b.urb->status=0; b.urb->actual_length=0; b.urb->error_count=0;
        for(int i=0;i<PACKETS;i++) { b.urb->iso_frame_desc[i].actual_length=0; b.urb->iso_frame_desc[i].status=0; }
        if(ioctl(fd,USBDEVFS_SUBMITURB,b.urb)<0) {failed++; lastStatus=-errno; return false;}
        submitted++;
        b.submitted=true; return true;
    }
    void run(int packet,int frame,int rate,int intervalTicks,int ticksPerSecond) {
        int64_t last=nowNs(), nextFrame=0; uint64_t phase=0;
        while(!stopping.load()) {
            void* completed=nullptr;
            if(ioctl(fd,USBDEVFS_REAPURBNDELAY,&completed)<0) {
                int e=errno;
                if(e==EAGAIN || e==EINTR) {
                    if(nowNs()-last>3000000000LL) { setError("USB 连续 3 秒无数据，录音已结束"); break; }
                    pollfd descriptor{fd,POLLOUT,0}; poll(&descriptor,1,20); continue;
                }
                setError(std::string("USB 设备断开或读取失败：")+strerror(e)); break;
            }
            auto* urb=static_cast<usbdevfs_urb*>(completed);
            auto* b=static_cast<Block*>(urb->usercontext); b->submitted=false;
            int64_t arrival=nowNs();
            this->completed++;
            if(!firstPacket.load()) firstPacket=arrival;
            if(urb->status) {failed++; lastStatus=urb->status;}
            std::vector<uint8_t> data; data.reserve(static_cast<size_t>(PACKETS)*packet);
            if(urb->status==-ENODEV || urb->status==-ESHUTDOWN) { setError("USB 麦克风已断开"); break; }
            int64_t valid=0;
            for(int i=0;i<PACKETS;i++) {
                const auto& p=urb->iso_frame_desc[i];
                phase+=static_cast<uint64_t>(rate)*intervalTicks;
                size_t nominalFrames=phase/ticksPerSecond; phase%=ticksPerSecond;
                if(p.status!=0) {
                    lastStatus=static_cast<int>(p.status); errors++; silence+=static_cast<int64_t>(nominalFrames);
                    data.insert(data.end(),nominalFrames*frame,0); continue;
                }
                if(p.actual_length>static_cast<unsigned>(packet) || p.actual_length%frame!=0) {
                    malformed++; setError("USB PCM 包长度与设备声道/位深不一致"); stopping=true; break;
                }
                ok++;
                if(!p.actual_length) empty++;
                else {
                    payload+=p.actual_length;
                    if(!minSize.load()||p.actual_length<minSize.load())minSize=p.actual_length;
                    if(p.actual_length>maxSize.load())maxSize=p.actual_length;
                    lastValid=arrival;
                }
                const auto* begin=b->bytes.data()+static_cast<size_t>(i)*packet;
                if(prefix.slot && prefix.frames<8192)prefix.add(begin,p.actual_length,frame);
                data.insert(data.end(),begin,begin+p.actual_length);
                valid += p.actual_length/frame;
            }
            // Requeue immediately; disk IO and processing run independently in the Java writer.
            if(!stopping.load() && !submit(*b)) { setError(std::string("USB 重提交失败：")+strerror(errno)); break; }
            if(!data.empty()) {
                if(valid>0) last=arrival;
                if(first.load()==0 && valid>0) first=arrival;
                std::lock_guard<std::mutex> lock(mutex);
                if(queued+data.size()>QUEUE_LIMIT) { overruns++; error="存储或音频处理跟不上 USB 输入，已安全停止"; cv.notify_all(); break; }
                int64_t frames=static_cast<int64_t>(data.size()/frame);
                received+=static_cast<int64_t>(data.size());
                queued+=data.size(); if(static_cast<int64_t>(queued)>highWater.load())highWater=queued;
                queue.push_back({std::move(data),nextFrame,arrival,valid});
                nextFrame+=frames;
                cv.notify_all();
            }
            if(nowNs()-last>3000000000LL) { setError("USB 3 s without valid PCM"); break; }
        }
        stopping=true;
        // Cancel and REAP before freeing memory; DISCARD does not itself complete a URB.
        int pending=0;
        for(auto& b:blocks) if(b.submitted) { ioctl(fd,USBDEVFS_DISCARDURB,b.urb); pending++; }
        cancelled=pending;
        auto drainUntil=nowNs()+200000000LL;
        while(pending>0 && nowNs()<drainUntil) {
            void* completed=nullptr;
            if(ioctl(fd,USBDEVFS_REAPURBNDELAY,&completed)==0) {
                static_cast<Block*>(static_cast<usbdevfs_urb*>(completed)->usercontext)->submitted=false;
                pending--;
            } else if(errno==EAGAIN) {
                pollfd descriptor{fd,POLLOUT,0};
                poll(&descriptor,1,10);
            } else if(errno!=EINTR) break;
        }
        remaining=pending;
        cv.notify_all();
    }
    void shutdown() {
        if(fd<0)return;
        stopping=true; cv.notify_all(); if(thread.joinable()) thread.join();
        if(fd>=0 && std::find(claimed.begin(),claimed.end(),as)!=claimed.end()) { usbdevfs_setinterface si{static_cast<unsigned>(as),0}; if(ioctl(fd,USBDEVFS_SETINTERFACE,&si)<0)release[0]=-errno; }
        for(auto it=claimed.rbegin();it!=claimed.rend();++it) { unsigned int number=static_cast<unsigned>(*it); if(ioctl(fd,USBDEVFS_RELEASEINTERFACE,&number)<0)release[*it==as?1:2]=-errno; }
        for(int iface:detached) { usbdevfs_ioctl op{iface,USBDEVFS_CONNECT,nullptr}; if(ioctl(fd,USBDEVFS_IOCTL,&op)<0)release[3]=-errno; }
        release[4]=static_cast<int>(cancelled.load()); release[5]=static_cast<int>(remaining.load());
        ::close(fd); fd=-1;
    }
    ~Capture() {
        shutdown();
        for(auto& b:blocks) std::free(b.urb);
    }
};
Capture* ptr(jlong v) { return reinterpret_cast<Capture*>(static_cast<intptr_t>(v)); }
}

// A read-only query. Settings must not disconnect the kernel audio driver to inspect a mic.
extern "C" JNIEXPORT jint JNICALL Java_com_nbrecorder_audio_NativeUsb_busTicks(JNIEnv*,jclass,jint fd) {
    const int speed=ioctl(fd,USBDEVFS_GET_SPEED,nullptr);
    return speed==3 ? 8000 : speed==2 ? 1000 : 0;
}
extern "C" JNIEXPORT jlong JNICALL Java_com_nbrecorder_audio_NativeUsb_open(JNIEnv* env,jclass,jint fd,jint as,jint ac,jboolean allowDetach) {
    auto* c=new Capture(); c->fd=dup(fd); c->as=as; c->ac=ac;
    if(c->fd<0 || !c->claim(ac,allowDetach) || !c->claim(as,allowDetach)) {
        int e=errno;
        std::string msg=(c->fd<0?"dup fd":("CLAIM_INTERFACE "+std::to_string(c->claimed.empty()&&ac>=0?ac:as)))+std::string(" errno=")+std::to_string(e)+" "+strerror(e)+"。请关闭其他 USB 音频应用并重新插拔。";
        delete c; fail(env,msg); return 0;
    }
    usbdevfs_setinterface si{static_cast<unsigned>(as),0};
    if(ioctl(c->fd,USBDEVFS_SETINTERFACE,&si)<0) { std::string e="errno="+std::to_string(errno)+" "+strerror(errno); delete c; fail(env,"SET_ALT_FAILED zero "+e); return 0; }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(c));
}
extern "C" JNIEXPORT jint JNICALL Java_com_nbrecorder_audio_NativeUsb_detached(JNIEnv*,jclass,jlong handle) {
    return handle ? static_cast<jint>(ptr(handle)->detached.size()) : 0;
}
extern "C" JNIEXPORT void JNICALL Java_com_nbrecorder_audio_NativeUsb_selectAlt(JNIEnv* env,jclass,jlong handle,jint alt) {
    auto* c=ptr(handle);
    if(!c || c->thread.joinable() || c->stopping.load() || alt<1 || alt>255) { fail(env,"无效的 USB 档位切换状态"); return; }
    if(!c->selectAlt(alt))fail(env,std::string("SET_ALT_FAILED errno=")+std::to_string(errno));
}
extern "C" JNIEXPORT void JNICALL Java_com_nbrecorder_audio_NativeUsb_watchPrefix(JNIEnv*,jclass,jlong handle,jint channels,jint slot,jint bits) {
    auto* c=ptr(handle);
    if(!c||c->thread.joinable())return;
    c->prefix.channels=channels;c->prefix.slot=slot;c->prefix.bits=bits;
}
extern "C" JNIEXPORT jdoubleArray JNICALL Java_com_nbrecorder_audio_NativeUsb_prefix(JNIEnv* env,jclass,jlong handle) {
    auto* c=ptr(handle);
    if(!c||!c->prefix.ready.load(std::memory_order_acquire))return nullptr;
    const auto& w=c->prefix;
    jdouble v[]={double(w.frames),double(w.unequal),w.sums[0]/w.frames,w.sums[1]/w.frames,double(w.digest)};
    auto a=env->NewDoubleArray(5);if(a)env->SetDoubleArrayRegion(a,0,5,v);return a;
}
extern "C" JNIEXPORT void JNICALL Java_com_nbrecorder_audio_NativeUsb_start(JNIEnv* env,jclass,jlong handle,jint alt,jint endpoint,jint packet,jint interval,jint rate,jint frame) {
    auto* c=ptr(handle);
    if(!c || c->thread.joinable() || alt<1 || alt>255 || packet<=0 || packet>49152 || frame<=0 || rate<=0 || interval<1 || interval>16) { fail(env,"无效的 USB 输入参数"); return; }
    int speed=ioctl(c->fd,USBDEVFS_GET_SPEED,nullptr);
    if(speed!=2 && speed!=3) { fail(env,"当前支持 USB Full/High Speed 音频设备，无法识别此总线速度"); return; }
    int ticks=speed==3?8000:1000, step=1<<(interval-1);
    int64_t needed=((static_cast<int64_t>(rate)*step+ticks-1)/ticks)*frame;
    if(needed>packet) { fail(env,"所选采样率超过 USB 接口档位带宽"); return; }
    if(!c->selectAlt(alt)) { fail(env,std::string("SET_ALT_FAILED errno=")+std::to_string(errno)); return; }
    c->blocks.resize(TRANSFERS);
    for(auto& b:c->blocks) {
        b.bytes.resize(static_cast<size_t>(packet)*PACKETS);
        b.urb=static_cast<usbdevfs_urb*>(std::calloc(1,sizeof(usbdevfs_urb)+PACKETS*sizeof(usbdevfs_iso_packet_desc)));
        if(!b.urb) { fail(env,"USB 缓冲区内存不足"); return; }
        b.urb->type=USBDEVFS_URB_TYPE_ISO; b.urb->endpoint=static_cast<unsigned char>(endpoint);
        b.urb->flags=USBDEVFS_URB_ISO_ASAP; b.urb->buffer=b.bytes.data(); b.urb->buffer_length=static_cast<int>(b.bytes.size());
        b.urb->number_of_packets=PACKETS; b.urb->usercontext=&b;
        for(int i=0;i<PACKETS;i++) b.urb->iso_frame_desc[i].length=static_cast<unsigned>(packet);
    }
    int submitted=0;
    for(auto& b:c->blocks) { if(!c->submit(b)) break; submitted++; }
    if(submitted!=TRANSFERS) {
        const int status=errno;
        std::string error=std::string("ISO_SUBMIT_FAILED errno=")+std::to_string(status);
        // Run cancellation on the worker, including partially submitted rings.
        c->stopping=true; c->thread=std::thread([c,packet,frame,rate,step,ticks]{c->run(packet,frame,rate,step,ticks);});
        fail(env,error); return;
    }
    c->thread=std::thread([c,packet,frame,rate,step,ticks]{c->run(packet,frame,rate,step,ticks);});
}
extern "C" JNIEXPORT jint JNICALL Java_com_nbrecorder_audio_NativeUsb_read(JNIEnv* env,jclass,jlong handle,jbyteArray target,jlongArray timing) {
    auto* c=ptr(handle); if(!c) { fail(env,"USB 会话已关闭"); return -1; }
    std::unique_lock<std::mutex> lock(c->mutex);
    c->cv.wait_for(lock,std::chrono::milliseconds(150),[c]{return !c->queue.empty()||c->stopping.load()||!c->error.empty();});
    if(!c->error.empty()) { fail(env,c->error); return -1; }
    if(c->queue.empty()) {c->readTimeouts++; return 0;}
    const auto& chunk=c->queue.front();
    const auto& data=chunk.data;
    if(env->GetArrayLength(timing)<3 || data.size()>static_cast<size_t>(env->GetArrayLength(target))) {
        fail(env,"USB PCM or timestamp buffer too small");
        return -1;
    }
    int count=static_cast<int>(data.size());
    jlong stamps[3]={chunk.startFrame,chunk.arrivalNs,chunk.validFrames};
    env->SetLongArrayRegion(timing,0,3,stamps);
    env->SetByteArrayRegion(target,0,count,reinterpret_cast<const jbyte*>(data.data()));
    c->delivered+=count; c->lastDelay=nowNs()-chunk.arrivalNs;
    c->queued-=data.size();
    c->queue.pop_front();
    return count;
}
extern "C" JNIEXPORT jlongArray JNICALL Java_com_nbrecorder_audio_NativeUsb_stats(JNIEnv* env,jclass,jlong handle) {
    auto* c=ptr(handle); if(!c)return nullptr;
    std::lock_guard<std::mutex> lock(c->mutex);
    jlong values[]={c->first.load(),c->errors.load(),c->silence.load(),c->received.load(),
        c->submitted.load(),c->completed.load(),c->failed.load(),c->ok.load(),c->empty.load(),
        c->malformed.load(),c->payload.load(),c->delivered.load(),c->firstPacket.load(),c->lastValid.load(),
        c->minSize.load(),c->maxSize.load(),static_cast<jlong>(QUEUE_LIMIT),static_cast<jlong>(c->queued),
        c->highWater.load(),c->overruns.load(),c->readTimeouts.load(),c->lastStatus.load(),c->lastDelay.load()};
    constexpr int n=sizeof(values)/sizeof(values[0]);
    auto a=env->NewLongArray(n); if(a)env->SetLongArrayRegion(a,0,n,values); return a;
}
extern "C" JNIEXPORT jintArray JNICALL Java_com_nbrecorder_audio_NativeUsb_release(JNIEnv* env,jclass,jlong handle) {
    auto* c=ptr(handle); if(!c)return nullptr;
    c->shutdown();
    auto a=env->NewIntArray(6); if(a)env->SetIntArrayRegion(a,0,6,c->release);
    delete c; return a;
}
extern "C" JNIEXPORT void JNICALL Java_com_nbrecorder_audio_NativeUsb_close(JNIEnv*,jclass,jlong handle) { delete ptr(handle); }
extern "C" JNIEXPORT void JNICALL Java_com_nbrecorder_audio_NativeUsb_stop(JNIEnv*,jclass,jlong handle) { auto* c=ptr(handle);c->stopping=true;c->cv.notify_all();if(c->thread.joinable())c->thread.join(); }
