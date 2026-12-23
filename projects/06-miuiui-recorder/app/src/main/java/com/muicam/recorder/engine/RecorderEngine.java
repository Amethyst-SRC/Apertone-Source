package com.miuicam.recorder.engine;


import com.miuicam.recorder.watermark.VideoStamp;
import com.miuicam.recorder.watermark.PhotoStamp;
import com.miuicam.recorder.gl.PreviewGlPipeline;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 闂傚倷鑳堕崢褔銆冩惔銏㈩洸婵犻潧妫撮懓鍨归敐鍜佹綗濞存粌缍婇弻锟犲炊閳轰椒绮堕梺鍛婃崄閸嬫劙鍩€椤掍緡鍟忛柛鐘愁殔鐓ゆ慨妞诲亾妤犵偞鐗犻獮鏍ㄦ媴鐟欏嫭鐝梻渚€娼婚梽鍕ｉ悽绺爎a2 + MediaRecorder 闂備浇宕甸崰鎰版偡閵夈儙娑樷攽鐎ｃ劉鍋?only + 闂傚倷鑳堕崢褔銆冩惔銏㈩洸婵犻潧妫撮懓鍨€掑锝呬壕濠碘槅鍋勯幊鎰板焵椤掆偓濠€杈ㄦ叏鐎靛摜纾?+ native remux闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦? *
 * <h3>婵犵數鍋為崹鍫曞箲娴ｅ壊娴栭柕濞у啫鐏婇梺鍓插亞閸犳捇鍩㈤弴銏＄厱妞ゆ劑鍊曢弸鎴犵箔閹达附鐓涘璺烘濞呭棝鏌ｉ悤鍌滅暠妞ゎ厼娲、娑橆煥閸曨偆锛忔俊鐐€栭悧妤€顫濋妸褏鐜婚柣鎰劋閻撱儲绻涢幋鐑嗙劷濠⒀勬礋閺岋綁濡堕崨顓т患闂傚洤顦甸幃妤呮晲閸屾稒鐝栭柣鐘冲姀閺呯娀寮婚悢鐑樺珰闁炽儴娅曢悵顖滅磽?/h3>
 * thyme闂傚倷鐒︾€笛呯矙閹存繐鑰挎い?10S / A13闂傚倷鐒︾€笛呯矙閹次诲洭顢涢悙鏉戜痪闂佸憡娲﹂崐瀣捶椤撴稑浜鹃柨婵嗙凹缁ㄧ晫鈧娲﹂崹浼存箒闂佹寧绻傚Λ娆戜焊娴煎瓨鐓熼柡宥冨劚閳ь剚绻堝? * <pre>
 *   MediaMuxer ctor          = OK
 *   MediaCodec.createByType  = OK闂傚倷鐒︾€笛呯矙閹存繐鑰挎い銊х埊.qcom.video.encoder.avc闂? *   MediaCodec.configure     = FAIL  CodecException 0xfffffc0e
 *   MediaRecorder.prepare    = OK闂傚倷鐒︾€笛呯矙閹存繐鑰?264 1080p30闂傚倷鐒︾€笛呯矙閹达附鍤愭い鏍仦閸?input surface闂? * </pre>
 * Java 闂備浇顕х换鎺楀磻濞戙垹纾瑰ù鐘差儏閸氳绻濇繝鍌氭灓闁搞倕鐗撻弻褑绠涢幘纾嬬濠碉紕鍋樼划娆撳蓟閿濆鏁婇柤濮愬€楅悰銏ゆ⒑閻熸壋鍋撻悢铚傛睏闂佸湱鎳撶€氫即銆佸☉銏犖ч柛銉㈡櫓濡茬洝ediaCodec + GL + MediaMuxer闂傚倷鐒︾€笛呯矙閹次诲洭顢涘鎹愨偓鎸庛亜韫囨挾澧曢悗姘槹閵囧嫰骞掑鍥у缂備降鍔嶉懝楣冨煡婢舵劕绠荤€规洖娉﹂姀銏″枑闁绘鐗忛崣鈧梺璇″枙缁瑩鍨鹃敃鍌氱闁哄倽鍎婚埀?
 * MediaRecorder 闂傚倷绀侀幖顐も偓姘卞厴瀹曞綊寮跺▎鎯ф櫊闂佸壊鍋呭ú鏍偪椤曗偓閺屾盯鍩勯崘鈺冩濠电偛鐗愬▔娑㈠煘閹达箑纾兼繝濠傚閻濐亜鈹戦悙鑼闁搞劌娼￠悰顔锯偓锝庡枛缁犳稒銇勯幒宥囧妽闁稿骸鐭傚娲箰鎼达絺妲堥梺鍝勭墱閸撴岸寮茬捄渚悑闁糕剝鐟ù鍕⒑闂堟侗妯堥柣鎾崇墕椤洭骞掗幊铏洴閹囧醇濠靛牅绱橀梻浣哄亾閺屻劑顢栭崶顒€鐒垫い鎺戝€归崵鈧梺鍝ュ枂閸旀垿宕洪埀? *
 * <h3>闂傚倸鍊搁崐鎼佹晝閵夛妇绠惧┑鐘叉储閳ь剙鍊块幊婊堟偨绾版ɑ鐏冮梺鍝勵槺閸嬬偞绔熼崱娑欏剹闁糕剝銇涘Σ鍫ユ煛閸屾繃纭跺褎姊荤槐鎺懳旈埀顒勊囬幍顔剧焿鐎广儱顦洿闂佹悶鍎弲鐐哄春?MediaRecorder</h3>
 * 闂?MediaRecorder 闂傚倷鑳堕崢褔銆冩惔銏㈩洸婵犲﹤鎳忓畷?mux 闂傚倸鍊搁崐鎼佹晝閵堝鍋柛銉戝苯娈樺┑鐐叉▕娴滄粎鐚惧澶嬪仯濞达絽鎲＄拹锛勭磼閳ь剚寰勯幇顓涙嫽婵犵數濮撮崐濠氬几閸愨斂浜滄い鎰╁焺閸庢劙鏌ㄥ☉娆忓妤犵偛顑呴…銊╁幢韫囨柨鐝遍梻鍌欑閹碱偊藟閿熺姴围闁告侗鍨虫径鍕⒒娴ｅ湱婀介柛鏂跨灱閳ь剚鍑归崰姘ｉ幇閭︽晜闁割偆鍠庨崜鐑樼箾鏉堝墽鍒伴柟璇х節閹敻濡舵径瀣幈濠殿喗顭囬崢褔鎮橀悩娴嬫斀妞ゆ棁顫夊▍濠勨偓娈垮櫘閸ｏ綁骞婂鍫濆瀭妞ゆ劑鍊楀В锝夋⒒娴ｅ湱婀介柛銊ф嚀閻ｇ兘顢楅埀顒勵敊韫囨稑閱囬柡鍥╁仧閺屽牓姊虹化鏇炲⒉妞ゃ劌鐗撳鑸电鐎ｎ偆鍘藉┑鐘诧工鐎氼厾娆㈤弻銉︾厱闁绘ê寮堕崳浠嬫煃瑜滈崜婵嬶綖婢舵劖鍋勬い鎺戝€归～? * 闂備礁婀遍崢褔鎮洪妸銉綎濠电姵鑹鹃弸渚€鏌曢崼婵囩煑婵炲矈浜弻娑氫沪閸撗€濮囬梺鎸庣☉濡繈寮婚悢鐑樺皰濠㈣泛锕ら弳娆撴煟閹炬潙鐏ラ柍钘夘樀楠炴ê鐣烽崶鍡磿缁辨帡鈥﹂幒鏃傦紵闂佸湱顫嬮崟鍨ч柟鑲╄ˉ閳ь剚褰冪€垫彃鈹戦悙鏉戠仸婵﹤顭峰畷浼村即閵忊晜鏅梺缁橆殔閻楀繘鍩㈤弮鍌楀亾楠炲灝鍔氶柟鍐查叄閹繝宕掗悙绮规嫽婵犵數濮撮崐濠氬几閸愵亖鍋?PTS闂傚倷绶氬褍螞濡ゅ懎纾归柟闂寸劍閸嬵亪鏌涢弴銊モ偓?3 闂傚倷绀侀幉锛勬暜閹烘嚦娑樷攽鐎ｎ亞顔囬梺瑙勫礃椤曆呯不閿濆鐓欓梺顓ㄧ畱閺嬫稒銇勯敐鍜佺吋闁? * 闂備浇宕甸崰鎰版偡閵夈儙娑樷攽鐎ｃ劉鍋?track 190.803 s / 闂傚倸鍊搁崐鎼佹晝閵夛妇绠惧┑鐘叉储閳?track 190.738 s闂?b>闂?64.6 ms</b>闂傚倷鐒︾€笛呯矙閹达附鍎楀ù锝堟閻捇鏌熺紒銏犳灈缂佲偓?50 ms 闂傚倷绀侀幉锛勬暜閸ヮ剙纾归柡宓懏娈兼繛鎾村焹閸嬫挸鈹? *
 * <p>闂傚倷绀佸﹢閬嶃€傛禒瀣；闁规崘绉ぐ鎺撳亹妞ゆ梻鍘ф慨锕傛⒑缂佹ɑ宕勯柛鈺傜墪椤洭顢旈崼婢晠鏌曢崼婵囩ォ濞寸厧娲幃妤呭垂椤愶絿鍑″銈嗗灥濞差厼顕ｉ锔界劶鐎广儱鎳愰娲⒑閻熸壆鎽犵紒顔肩Ф閸掓帡鏁冮崒娑氬幘婵犻潧鍊搁ˇ顔捐姳閼姐倗纾奸悹浣哥－缁愭棃鏌＄仦鐣岀劯鐎规洖鐖兼俊鐑藉閻樺崬顥氬┑鐐舵彧缂嶁偓婵☆偄瀚埢鎾诲箥椤旂懓浜鹃柛锔诲弾閻掑墽鈧娲﹂崜鐔风暦椤栫偛绠婚悹鍥皺椤?16-bit PCM WAV闂傚倷鐒︾€笛呯矙閹达附鍎楀〒姘ｅ亾妤犵偞鍨块弫鎰緞鐎ｎ亖鍋撻悜鑺ョ厱闁挎棁顕ч獮妤呮煙閻熸壆澧㈢紒杈ㄥ笚瀵板嫮鈧綆浜為悷鎻掆攽閿涘嫬浠滈柛濠傜仢椤繘鎳￠妶鍌氫壕婵炴垶顏鍫熷亗闁割偁鍎查悡? * {@link #recordingStartBoottime} / 闂傚倸鍊搁崐鎼佹晝閵娿儮鏋嶉柡鍥╁Ь婵櫕銇勯弴妤€浜鹃梺纭呮珪閻╊垶銆侀弮鍫濈妞ゆ挾濮烽弳銏ゆ⒒?{@code startedAtNanos} 缂傚倸鍊搁崐鐑芥倿閿曞倹鍋￠柕澶嗘櫅閸氳銇勯幘鍗炵仾闁? * 闂傚倷绀侀幖顐︽偋閸愵喖纾婚柟鍓х帛閻撴洘鎱ㄥ鍡楀闁告垼顫夐幈銊ヮ潨閸繍娲紓?native remux 缂傚倸鍊风欢锟犲窗閺嶃劍娅犲ù鐘差儏閻忚櫕淇婇姘辨癁闁稿鎹囧Λ鍐ㄢ槈濮樻瘷銊х磽閸屾氨孝闁绘鎹囬幃浼搭敊閻愵剙纾梺鍛婄箓鐎氼厼鈻嶉姀銈嗏拺?MP4闂傚倷绶氬褍螞濡ゅ懎纾瑰瀣閸嬫牠寮堕崼娑樺闁崇粯姊归妵鍕疀閹捐泛鈪遍梺鍛婄懅閸嬫挾鎹㈠┑濠庢Ъ闂佸憡鏋崨顕呮綗濠殿喗顨堥。鐙?闂傚倷鑳堕崕鐢稿疾濠靛瑤澶愬箛闁附鏅?/ 缂傚倸鍊风欢锟犲垂闂堟稓鏆﹂柣銏ゆ涧閸ㄦ繈鏌ｉ幋鐐冩粓宕戦敐澶嬬叆闁哄洦顨呮禍楣冩⒑閸涘鐒藉┑顔炬暬钘濋柣妤€鐗婇崕鐔搞亜閺嶃劎鐭屾い?
 * 闂傚倷鐒﹂幃鍫曞磿閾忣偅鍙忛柣銏犲閺佸棙绻濋棃娑卞剰缂佲偓閸岀偛绾ч柛顐ｇ濞呭棝鏌￠崱妤冪闁哄本绋戦～婵嬵敆閳ь剟銆冨▎鎴犵＜闁哄倽娉曢幗鐘电磼妤︽寧顥夐摶鏍煃瑜滈崜鐔肩嵁閸愨晜鍎熼柕蹇娾偓鎰佹蒋闂備線娼ч…鍫ュ磹閺囥垹鏋侀柍鍝勬噺閻撶喐銇勯弬娆剧吋婵″墽鍏橀弻? *
 * <pre>
 *   Camera2 闂傚倷绀侀崯鍧楀储濠婂牆纾婚柟鍓х帛閻撳啴鏌涜箛鎿冩Ц濞存粎绌籸eview闂傚倷绀侀崯鍧楀储濠婂牆纾婚柟鍓х帛閻撳啴鏌涜箛鎿冩Ц濞存粓绠栧?TextureView
 *      闂傚倷绀侀悿鍥綖婢舵劕钃熼柨鐔哄Т缂佲晠鏌曡箛瀣偓鏇㈡偂濮椻偓閺屽秷顧侀柛鎾跺枛瀹曟椽鎮欓崫鍕姦濡炪倖甯掔€氼剟鎮″鈧弻宥堫槾闁瑰弶娼塩ord闂傚倷绀侀崯鍧楀储濠婂牆纾婚柟鍓х帛閻撳啴鏌涜箛鎿冩Ц濞存粓绠栧娲礃閹绘帒杈呴梺绋款儐閹瑰洭寮?MediaRecorder闂傚倷鐒︾€笛呯矙閹达附鍋嬮柟鏉垮簻缂嶆牠鎮楅敐搴′壕缂?only MP4闂? *   UAC 闂傚倷鑳堕崕鐢稿疾濠靛瑤澶愬箛闁附鏅?闂傚倷绀侀崯鍧楀储濠婂牆纾婚柟鍓х帛閻撳啴鏌涜箛鎿冩Ц濞存粎绐卻bfs闂傚倷绀侀崯鍧楀储濠婂牆纾婚柟鍓х帛閻撳啴鏌涜箛鎿冩Ц濞存粓绠栧?PCM 闂? *   闂?缂傚倸鍊风欢锟犲垂闂堟稓鏆﹂柣銏ゆ涧閸ㄦ繈鏌ｉ幋鐐冩粓宕戦敐澶嬬叆闁哄洦顨呮禍楣冩⒑閸涘鐒藉┑顔炬暬钘?闂傚倷绀侀崯鍧楀储濠婂牆纾婚柟鍓х帛閻撳啴鏌涜箛鎿冩Ц濞存粓绠栧娲礃閹绘帒杈呴梺绋款儐閹瑰洭寮诲澶婄濠㈣泛锕ｆ竟鏇㈡⒒娴ｇ鏆遍柛妯荤矒瀹曟垿骞樼紒妯煎帗闂佺绻愰ˇ顖涚妤ｅ啯鈷戦柛鎰絻鐢劑鏌涚€ｎ偅宕岄柡?PCM 闂傚倷绀侀崯璺ㄧ不瀹ュ纾归柟鐗堟緲閻?WAV闂傚倷鐒︾€笛呯矙閹存繍鐒介柣鈺冭厫ive 闂傚倷绀侀幉锟犲礉閺嶎厽鍋＄憸宥囧弲闂婎偄娲︾粙鎺楀疾? *                             闂? *                     native remux闂傚倷鐒︾€笛呯矙閹达附鍋嬮柟鏉垮簻缂嶆牠鎮楅敐搴′壕缂佹唻缍侀弻鐔衡偓娑欘焽缁犳捇鏌￠崒鍐ㄦ处閸婂灚绻涢幋鐐垫噽婵炲牊鐟ラ埞鎴﹀煡閸℃绫嶉梺鍝勮嫰閹虫挾绮诲☉娆愬劅闁挎繂娲ら埀?+ PCM 闂傚倸鍊搁崐鎼佹晝閵堝鍋柛銉戝苯娈樺┑鐐叉▕娴滄繈寮查鍕€堕柣鎰綑閸斻倝鏌ｉ敃鈧…鐑藉蓟濞戞埃鍋撻敐搴濈敖缂佺姾娅曠粋宥呪槈閵忊€斥偓鐢告⒒閸喓銆掔紒澶庢缁辨挸顓奸崨顖氣叺闂? *                             闂? *                        MediaStore 闂傚倷绀侀幉锟犳偡閿曞倸鍨傞柣銏㈡暩閸? * </pre>
 */
public final class RecorderEngine {

    private static final String TAG = "MCAM_ENGINE";

    public enum State {IDLE, PREPARING, RECORDING, STOPPING, REMUXING}

    /** 闂傚倸鍊搁崐鎼佹晝閵堝鍋柛銉戝苯娈樺┑鐐叉▕娴滄粎鐥閺屾洘寰勫☉姗嗘喘闂佺粯鐗犳禍鍫曞蓟閵娿儮妲堟俊顖氱仢椤忣參鎮峰鍕╅柛銉ｅ妼娴犳椽姊洪棃娑辩劸闁稿﹥顨婇幊婵囥偅閸愨晝鍘搁梺鍛婂姧缁犳垿宕濆杈╃＜缂備焦蓱閳锋劗绱掔€ｎ亶妲归柟顖涙閸ㄦ儳鐣烽崶锔剧闂傚倷鑳堕、濠囶敋閺嶎厼绐楁繛鎴欏焺閺佸﹪鏌涢妷顔荤暗濞存粌缍婇弻锟犲炊閵婂洦宀稿畷?*/
    public enum AudioSource {NONE, UAC_DIRECT, SYSTEM_MIC, SYSTEM_FALLBACK, UAC_TO_SYSTEM}

    public interface Listener {
        void onStateChanged(State s);
        default void onLensCapabilitiesChanged(){}

        void onSegmentFinished(SegmentResult r);

        void onError(String message, Throwable t);
    }

    /** 婵犵數鍋為崹鍫曞箰閹绢喖纾婚柟鎯ь嚟缁犻箖鏌涢鐘插姕婵炴嚪鍛＝鐎广儱鎳愭晥閻庤娲樺畝绋跨暦濠婂嫭濯撮柛锔诲幗濞堢鈹戦悙鑼憼缂侇偄鍊垮畷銊╊敇濞戞瑥鐦堕梻?*/
    public static final class SegmentResult {
        public final int index;
        public final long startedAtMs;
        public final long durationMs;
        public final boolean videoOk;
        public final AudioSource audioSource;
        public final boolean remuxOk;
        public final MediaStoreSink.Published published;
        public final long videoUs;
        /**
         * Track durations read back from the muxed MP4, in microseconds.
         * These are what ffprobe reports as stream durations, and they are
         * the only sound basis for an A/V length difference. Zero means
         * "not measured", in which case avDeltaMs() reports -1 rather than a
         * misleading number.
         */
        public long videoTrackUs;
        public long audioTrackUs;
        public final long audioUs;
        /** 闂傚倸鍊搁崐鎼佹晝閵夛妇绠惧┑鐘叉储閳ь剙鍊垮畷濂稿即閻斿嘲澹嗙紓鍌欑椤戝棝顢栧▎鎾冲惞闁绘绮崑鈩冪箾閸℃绠叉い銉ｅ灪閵囧嫰鏁愰崨顖氱厽闂佽鍨伴崯鏉戠暦閻旂⒈鏁冮柨娑樺婢у墽绱撻崒娆戭槮妞わ富鍠氬Σ鎰邦敊閻愵剦娼熷┑鐐叉閸╁牓寮抽悥蹇涙⒒娴ｇ懓顕滅紒瀣灴绡撻柍褜鍓涚槐?0 闂備浇宕甸崑鐐电矙韫囨稑绀夐幖娣妼妗呭┑顔筋焾閸╂牠藟婵犲洦鐓欓柛鎾茶兌閹藉倿鏌￠崱鎰姦闁哄矉绻濆畷銊╊敊閸噮妫熺紓鍌欐祰妞存悂宕归崼鏇炵疄闁靛ě鈧崑鎾绘晲閸涱収鏆㈢紓浣插亾濠靛顕甿ux 闂傚倷绀侀幖顐﹀疮椤栫偛纾块柤鍦閿涘倸鈹戦钘夌缂侇噮鍨跺畷婵嬪箣閿曗偓閻?*/
        public final long audioOffsetUs;
        public final String note;

        SegmentResult(int index, long startedAtMs, long durationMs, boolean videoOk,
                      AudioSource audioSource, boolean remuxOk,
                      MediaStoreSink.Published pub, long videoUs, long audioUs,
                      long audioOffsetUs, String note) {
            this.index = index;
            this.startedAtMs = startedAtMs;
            this.durationMs = durationMs;
            this.videoOk = videoOk;
            this.audioSource = audioSource;
            this.remuxOk = remuxOk;
            this.published = pub;
            this.videoUs = videoUs;
            this.audioUs = audioUs;
            this.audioOffsetUs = audioOffsetUs;
            this.note = note;
        }

        /** 闂傚倸鍊搁崐鎼佹晝閵堝洤顥氭い鎾卞灩閺嬩礁螖閿濆懎鏆欑紒顐㈢Ч閺屾盯顢曢敐鍡欘槰濠殿噯绲鹃崝妤呭焵椤掑倹鍤€濠㈢懓锕畷鎶筋敍濠婂嫷娼熷┑锛勫亾閹偤姊绘担鐟邦嚋缂佸鍨跨瘬闁逞屽墰缁辨帗娼忛妸銊╂祵1 闂傚倷绀侀幉锛勬暜閸ヮ剙纾归柡宓懏娈兼繛杈剧悼閸庛倝宕崫鍔藉綊鏁愰崨顔跨濠电姭鍋?<50闂?*/
        /**
         * A/V length difference, measured from the CONTAINER, not from capture
         * timestamps.
         *
         * <h3>Why the old number was wrong</h3>
         * It computed {@code |videoUs - audioUs|}, i.e. subtracted two capture
         * timestamps. Those describe when the first sample of each stream was
         * taken, not how long each stream is. A take whose video and audio both
         * start 540 ms apart but run the same length produced
         * {@code deltaMs=540}, while the finished file actually had video 6.820 s
         * and audio 6.865 s -- a real difference of 44.5 ms.
         *
         * <p>The criterion is therefore redefined: the number reported here must
         * be the difference between the two TRACK DURATIONS in the muxed file,
         * which is what {@code ffprobe -show_entries stream=duration} reports.
         * When {@link #trackDurationsUs} is available it is used; otherwise the
         * method reports -1 rather than falling back to the misleading timestamp
         * difference.
         *
         * @return |videoTrackDuration - audioTrackDuration| in ms, or -1 when the
         *         container has not been measured yet
         */
        public long avDeltaMs() {
            if (videoTrackUs <= 0 || audioTrackUs <= 0) {
                return -1;
            }
            return Math.abs(videoTrackUs - audioTrackUs) / 1000;
        }

        @Override
        public String toString() {
            return "seg#" + index + " dur=" + durationMs + "ms vOk=" + videoOk
                    + " audio=" + audioSource + " mux=" + remuxOk
                    + " videoUs=" + videoUs + " audioUs=" + audioUs
                    + " deltaMs=" + avDeltaMs() + " offsetUs=" + audioOffsetUs
                    + " pub=" + (published != null) + (note != null ? " note=" + note : "");
        }
    }

    private final Context app;
    private final com.miuicam.recorder.settings.CameraSettings cameraSettings;
    private final CameraManager cm;
    private final HandlerThread thread;
    private final Handler handler;
    private volatile RecordingAudio recordingAudio;
    private volatile RecordingAudio previewAudio;
    private RecordingAudio closingPreviewAudio;
    private boolean wantsAudioPreview;
    private boolean showEffectLevels;
    private final Runnable syncAudioPreview = this::syncAudioPreview;
    private final MediaStoreSink sink;
    private final MediaProbeHolder probe = new MediaProbeHolder();

    private volatile Listener listener;
    private volatile State state = State.IDLE;
    private volatile Integer recordingDevicePose;
    /** Paused flag for the current take; mirrors MediaRecorder.pause(). */
    private volatile boolean pausedState;

    // 闂傚倷鑳堕崕鐢稿疾濞戙垹绠熼柍銉︽灱閺€锕傛煃?
    private CameraDevice device;
    private CameraCaptureSession session;
    // Owned by the camera handler. A late open callback must never reacquire
    // hardware after the activity has paused or switched to another lens.
    private long cameraGeneration;
    private volatile boolean cameraClosed = true;
    private final SurfaceTexture previewTexture;
    private Surface previewSurface;
    private Size videoSize = new Size(1920, 1080);
    /**
     * The size the CAMERA outputs for preview (drives cameraTexture buffer).
     * Separate from {@link #videoSize}: the encoder may record 1920x1080 while
     * the preview stream is a different size. Conflating the two is how the
     * camera preview buffer ended up mismatched with the GL output surface.
     */
    private Size previewSize = new Size(1920, 1080);
    /** 濠电偟顥愰崑鎰叏閻㈢绀夐柛娑欐綑闂傤垶鏌曟繝蹇涙缂佲€冲€块弻娑橆潩椤撶偟鍘愮紓浣介哺閻燂箓骞嗛弮鍫熸櫆闁兼祴鏅濋ˇ顐︽⒑閹稿海鈽夐柡鍫墮椤洭鎮介崨濠傛疁?SENSOR_ORIENTATION闂?*/
    private volatile int sensorOrientation;
    /** 闂備礁鎼€氼剚鏅舵禒瀣︽慨妯挎硾缁秹鎮楅敐搴″箺缂佷緡鍣ｉ弻銊モ槈濡厧顣洪柣搴ゎ潐婵炲﹪寮鍡楃窞婵炴垶姘ㄩˇ顕€姊洪崫鍕垫Ф闁稿孩鎸冲畷?WindowManager 闂?defaultDisplay闂?*/
    private volatile int displayRotationDeg;
    /** 闂傚倸鍊甸崑鎾寸節婵犲倸鏆斿ù鐘茬墦閺岋繝宕奸悢铏圭暤闂佽鍠楃划鎾诲极瀹ュ鎹堕柣鏇熼挕S_FACING闂備焦瀵х粙鎴βㄩ埀顒傜磼?=闂?1=闂備礁鎲￠懝鍓ц姳濞差亜鐒垫い鎺嗗亾闁稿﹪顥撻崚鎺撴償閵婏箑浠洪梺闈涱焾閸婃鎳濇ィ鍐╃厱闁归偊鍓欓弳閬嶆煟閿濆鐣虹€殿喕鍗抽、娑橆潩椤撶偛澧鹃梻鍌氬€甸崑鎾寸節婵犲倸鏆欓柛鎾炽偢閺屻劌鈽夊Ο渚缂備焦顨呴ˇ闈涚暦閹存繍娼╂い鎾跺枔閻ㄥ姊洪幖鐐插妞ゆ垵鎳樺畷瑙勭鐎ｎ亝顥濆銈嗘尰婢规洟宕?*/
    private volatile int lensFacing = 1;
    /**
     * The operatingMode this line asks the HAL for. Always 0 (normal) today.
     * Kept as a field so {@link #guardOperatingMode} has one place to validate
     * against, instead of scattering literals.
     */
    private int requestedOperatingMode = 0;
    private int fps = 30;
    private volatile boolean videoMode;
    private boolean edgeOffSupported;
    private boolean qualityNoiseReductionSupported;
    private long qualityWindowStart;
    private long qualityFirstFrame;
    private int slowQualityWindows;
    private volatile com.miuicam.recorder.gl.PreviewGlPipeline videoFilter;
    public boolean canAdjustTone(){return !recording || videoFilter!=null;}
    private Surface encoderSurface;
    private volatile int selectedVideoFps = 30;
    private int segmentFps;
    private final CameraBench bench;
    private boolean reportVideoProcessing;
    private volatile boolean testingFps;
    private volatile List<VideoFormat> formats = java.util.Collections.emptyList();
    private List<VideoFormat> detectedFormats = java.util.Collections.emptyList();
    private VideoFormat selectedFormat;
    private final java.util.Set<String> verifiedHighRate = new java.util.HashSet<>();
    private String formatProbeKey;
    private boolean formatProbePending;

    public List<VideoFormat> videoFormats() { return formats; }

    private void applyVideoTone(CaptureRequest.Builder b, CameraCharacteristics camera) {
        String profile = cameraSettings.get("video.tone", "系统默认");
        if ("系统默认".equals(profile) || camera == null || !supportsMode(
                camera.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES),
                CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE)) return;
        Integer limit = camera.get(CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS);
        if (limit == null || limit < 2) return;
        int count = Math.min(limit, 64);
        float[] points = new float[count * 2];
        double gain = "Log".equals(profile) ? 15.0 : 0.6 / 0.09;
        for (int i = 0; i < count; i++) {
            double x = (double)i / (count - 1);
            double y = "Rec.709".equals(profile)
                    ? (x < 0.018 ? 4.5*x : 1.099*Math.pow(x, 0.45)-0.099)
                    : Math.log1p(gain*x)/Math.log1p(gain);
            points[2*i] = (float)x;
            points[2*i+1] = (float)y;
        }
        b.set(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE);
        b.set(CaptureRequest.TONEMAP_CURVE, new android.hardware.camera2.params.TonemapCurve(points, points, points));
    }

    private void applyVideoStabilization(CaptureRequest.Builder b, CameraCharacteristics camera) {
        int[] electronic = camera.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
        int[] optical = camera.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
        if (supportsMode(electronic, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)) {
            b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
            if (supportsMode(optical, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF))
                b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
        } else if (supportsMode(optical, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)) {
            b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
        }
    }

    private Range<Integer> recordingRange(int rate) {
        Range<Integer> best = null;
        for (Range<Integer> range : Caps.fpsRanges(characteristics)) {
            if (range.getUpper() == rate && (best == null || range.getLower() > best.getLower())) best = range;
        }
        return best != null ? best : new Range<>(rate, rate);
    }
    private volatile String cameraId;

    // 閻熸粎澧楀ú鏍春?
    private MediaRecorder recorder;
    private File segmentVideo;
    private long segmentStartMs;
    private int segmentIndex;
    private volatile boolean recording;

    // 闂傚倸锕ら悿鍥ь嚈?
    private long recordingStartBoottime;
    private static final long SPACE_RESERVE = 128L * 1024 * 1024;

    private final File workDir;
    /** 闂傚倷绀侀幉锟犳嚌妤ｅ啯鍋嬮柟閭﹀墻閸ゅ牓鏌ц箛鎾磋础婵☆偒鍨堕幃褰掑箒閹烘垵唯闂佸搫琚崐婵嬪蓟閿熺姴绀嬮梻鍫熺〒娴犫晠姊虹拠鈥崇仧闁绘帪绠戦…鍥╂嫚閸欏倻鍠栭幃婊兾熼崹顔藉創闂備浇宕垫慨鐑藉磿閵堝鏄ュ┑鐘插椤洘淇婇悙顒傚礉lease 闂傚倷绀侀幖顐﹀疮椤栫偛纾垮┑鍌涙偠閳ь剙鎳橀弫鍐磼濞戞ü缂撻梻渚€娼ч…鍫ュ磿閹惰棄姹插┑鐘插绾惧吋绻涢幋鐑囦緵婵℃彃缍婇弻鈩冩媴閸涘﹨纭€婵炲瓨绮嶉幃鍌炵嵁濮椻偓瀹曘劑顢涘搴⑿㈤梻?*/
    private volatile boolean finishThreadAlive;

    public static final class MediaProbeHolder {
        public volatile boolean realtimeEncodeAvailable;
        public volatile boolean recorderAvailable = true;
        public volatile String raw = "";
    }

    public RecorderEngine(Context ctx, SurfaceTexture previewTexture) {
        this.app = ctx.getApplicationContext();
        bench = CameraBench.open(app);
        cameraSettings = new com.miuicam.recorder.settings.CameraSettings(app);
        this.cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        this.sink = new MediaStoreSink(app);
        this.previewTexture = previewTexture;
        this.thread = new HandlerThread("MCAM_Cam");
        this.thread.start();
        this.handler = new Handler(thread.getLooper());
        this.workDir = new File(app.getFilesDir(), "recording-work");
    }

    public MediaProbeHolder probe() {
        return probe;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public State state() {
        return state;
    }

    /** The accepted device pose used for this take, or null in preview. */
    public Integer recordingDevicePose() { return recordingDevicePose; }

    /** 婵炵鍋愭慨鐢稿礉閸涙潙闂柕濠忛檮缁″倿鏌涘顓炵厐缂佽鲸鐟﹂幆鏃堟晜閼测晝顦梺?*/
    public int sensorOrientation() {
        return sensorOrientation;
    }

    /** 闂佸搫瀚晶浠嬪Φ濮樿泛绫嶉悗锝庡幗缁侇噣鏌ㄥ☉妯煎閻庤濞婇弫宥嗗緞閸艾浜?*/
    public int displayRotationDegrees() {
        return displayRotationDeg;
    }

    /**
     * 闁荤姳绶ょ槐鏇㈡偩缂佹ɑ鍎熼柡鍐ｅ亾闁哄矉绠撳畷婵嬫偐閹绘帞鍘掔紓浣瑰劤濠€閬嶅箖婵犲洤閿ら柟閭﹀幘閸ㄧ厧鈽夐幘绛瑰姛婵炲牊鍨垮顔锯偓锝庡幗缁侇噣鏌涢敃鈧悧濠囧汲閻旂厧违?
     *
     * <p>闂佺娴氶崜娆戞閿熺姵鏅慨婵堝潑code (sensorOrientation - displayRotation + 360) % 360}闂?
     *
     * <p><b>濠电偛顦崝宥夊礈娴煎瓨鏅柛? 闂佽桨鐒﹂悷銊╊敊閸曨垱鏅?/b>闂佹寧绋掗绐ode SurfaceTexture.getTransformMatrix()} 閻庤鐡曠亸娆戝垝?
     * 闂佸憡鐗曢幊搴ㄥ箚閸喓顩查柛鈩冩礈椤忚鲸绻涢崱蹇婂亾閼碱剛鐓犳繛纾嬪亹婵敻宕濋崨鏉戦棷闁靛鍎遍悡鍌滅磼閹勮础闁诡喖锕幆鍐礋椤愩倕鏁ょ紒缁㈠幐閸嬫捇鏌￠崟顓炐㈤柣銊у█婵℃挳宕掑┑鍫㈩啇闂備焦褰冮惉濂告偩婵犳艾绀勯柣鎴炆戦梽宥夋煟閵娿儱顏い顐ｎ殕閹?*婵炴垶鎸哥粔闈浳?*闁荤喐娲戦悞锕€螞閵堝鍤囬柟瀛樼箓缂嶅矂鏌涢弮鍌氼€撶紒?
     * 闂佸吋婢橀張顒€危?婵犵鈧啿鈧綊鎮樻径灞藉闁煎鍊楅崺鐘绘煛閸曨厼孝闁汇劎濮电粙澶婎吋閸滀礁娈搁梺鎸庣☉閼活垳鑺遍懠顒佸珰闁靛鍓径鎰；闁割煈鍣Ο瀣倶?闂侀潧妫楅崐璺ㄥ垝椤栨粍濯?{@code texQuarterTurns=0}
     * 闂佹寧绋戦悧鍡涙偩椤掑嫬绀傞柕濞垮€撶换鍡椕归悩鍝勫惞闂侇喖顕槐鎺楁偆閸屾粎顦梺鎸庣☉閼活垵銇愯瀵灚寰勬繝鍐惈闁诲骸婀遍崑鐐电矈鐎靛憡瀚氬ù锝堫潐椤牕螞閹殿喖孝闁逞屽墯鐢顪冮崒鐐茬鐎广儱娲﹂弳蹇涘级閳哄倻鎳侀梺鍙夌矒瀹曟劗绮悰鈥充壕?
     *
     * @return 0..3闂佹寧绋戦悧鍡楋耿閳ь剟鏌℃担绋跨盎缂?
     */
    public int requiredQuarterTurns() {
        int deg = ((sensorOrientation - displayRotationDeg) + 360) % 360;
        return (deg / 90) % 4;
    }

    /** The camera's preview stream size (not the recording size). */
    public Size previewSize() {
        return previewSize;
    }

    public Size videoSize() {
        return videoSize;
    }

    public int fps() {
        return fps;
    }

    public boolean isRecording() {
        return recording;
    }


    public Handler handler() {
        return handler;
    }

    /**
     * 闂備浇宕垫慨宕囨媼閺屻儱鐤炬繝闈涙灩鐟欏嫬绶為柟閭﹀墮閻濇﹢姊虹紒妯虹仸闁挎岸骞嗛悢闀愮箚妞ゆ劧绲剧欢鏌ユ倵濮樼厧鐏﹂柨婵堝仜椤撳ジ宕堕妸锔筋唶闁荤喐绮嶉崹鐟扳枎閵忋値鏁囬柕蹇曞Х椤︹晠姊洪崨濠勭畵閻庢凹鍓熼幃锟犲磼閻愯尙楠囬梺鍐叉惈閸婂骞婃笟鈧?Surface闂傚倷鐒︾€笛呯矙閹达附鍋嬪┑鐘插亞閻掍粙鏌ｉ姀鐘冲暈闁?{@code PreviewGlPipeline.cameraSurface()}闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦?     *
     * <p>M3 闂?LUT 闂傚倷绀侀幉锟犳偡椤栨稓顩叉繛鍡樺灩缁€濠囨煛閸愩劎澧涢柛瀣ㄥ姂閺屾洘绻涢崹顔瑰亾濡ゅ懏鍤岄柟顖ｇ仜濞戙垹绾ч柛顭戝櫘娴煎倸顪冮妶搴′簻缂佸缍婂顐㈩吋閸滀焦鍍垫俊鎻掓湰閻楁洟骞冩担铏圭＝濞达絽鎼禍楣冩倵缁楁稑鍚?     * {@code Camera2 闂?SurfaceTexture(OES) 闂?GLSL 3D LUT 闂?TextureView}闂?     * 缂傚倸鍊搁崐鎼佸磹瑜版帗鍋嬫繝濠傜墛閸嬪绻濇繝鍌涘櫤鐎规洖顦伴妵鍕冀閵婏妇娈ょ紓浣瑰姉閸嬨倝寮婚妸銉㈡婵☆垳绮。绯磀iaRecorder闂傚倷鐒︾€笛呯矙閹次诲洭骞嶉鐟颁壕闁挎繂瀚粣鏃堟煙椤栨艾鏆ｇ€规洜鍠栭、妤佹媴閸ラ鐣甸柡宀嬬到閳诲骸螣閸濆嫷娼鹃梻?surface闂傚倷鐒︾€笛呯矙閹寸偟闄勯柡鍐ㄥ€荤粻鏂款熆鐠鸿櫣鐏辩痪?GL闂?     * 闂傚倷绀佸﹢閬嶃€傛禒瀣；闁规崘绉ぐ鎺撳亹妞ゆ梻鍘ф慨锕€顪冮妶蹇曞矝闁哄懏绻堥獮澶愬箻椤斿ジ鍞堕梺鎸庣箓濞诧箓顢欏澶嬧拺闁兼祴鏅╅弨鎵偓娈垮枟閹稿墽鍒掗鐐垫殕闁告洦鍋嗛娲⒑瑜版帒浜伴柛鐘崇墵閵嗗倹绻濆顓炰化闁诲函缍嗘禍婊堝汲閵忕媭鐔嗛柣鐔峰簻闊剛鈧鍠曢崡鎶姐€佸☉妯锋瀻闁瑰搫妫欑€氭盯姊绘担鍛婃儓妞わ富鍋婂畷婊冣攽閸狀噯缍侀獮瀣偐閸愭彃骞戞俊鐐€栧濠氬储瑜旈幃妤呮嚒閵堝倸浜炬繛鍫濈仢閺嬫捇鏌涚€ｎ偅宕岄柡宀嬬秮婵℃悂濡烽妷顔荤磾闂備胶鎳撻埀顒傚枎娴滃綊鏌熼悷鏉款伃妞ゃ垺鐩俊鍫曞炊閳哄﹥袩闂傚倷鑳堕幊鎾绘偤閵娾晛绀夋俊銈勭劍濞呯娀鏌″搴′簼閻?M4 闂傚倷绀侀幖顐﹀磹娴犲缍栧鑸靛姂閳?A 缂傚倸鍊风粈渚€宕愰挊澶屾殾闁汇垻顭堥崥褰掑箹濞ｎ剙鐏╃紒鍓佸仱閺屾盯寮撮妸銉ョ闂佺锕﹂崑銈夊蓟閵娿儮妲堟慨妤€妫欒倴闂?     *
     * <p>闂傚倸顭崑鍕洪妶澶婄疇婵せ鍋撳┑锛勵棎缁犳稑鈽夊Ο璇茬ザ?{@link #open} 婵犵數鍋為崹鍫曞蓟閵娾晩鏁勯柛娑卞枟濞呯娀鏌ｅΟ铏逛粵閻庢凹鍓熼弻娑㈠箛閸忓摜鍑归梺鍝勬缁绘﹢寮婚妸銉㈡婵炲棙鍨熷Λ鈺冪磽?null 闂備浇宕甸崑鐐电矙韫囨稑绀夐幖娣妼妗呭┑顔筋焾濞夋盯鎮欐繝鍥ㄧ厽闁归偊鍘肩徊濠氭煟閹惧啿鈧潡寮婚敐澶婄厸濞达絿鍎ら幉濂告煟閵忊晛鐏犻柣掳鍔戦弫宥夊箛閺夎法顦板銈嗘礀閹冲繒绱炲畝鍕拺闁圭娴烽埥澶愭煟濡も偓閿曘倛鐏?LUT闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦?     */
    public void setPreviewSurface(Surface glPreviewSurface) {
        this.externalPreviewSurface = glPreviewSurface;
    }

    private Surface externalPreviewSurface;
    private PreviewGlPipeline previewPipeline;
    public void setPreviewPipeline(PreviewGlPipeline pipeline) { previewPipeline = pipeline; }
    private com.miuicam.recorder.tone.ToneEngine tone;
    public void setTone(com.miuicam.recorder.tone.ToneEngine value){tone=value;}

    // ---- 闂傚倷绀佺紞濠傤焽瑜旈、鏍川椤旇棄寮块梺鍐叉惈閹冲海绮诲畷鍥ㄥ枑鐎广儱顦弰銉︿繆閵堝嫰妾峰ù婊勭矒閺岋綀顦查柟鑺ョ矌缁牓宕? 闂傚倷鐒﹂惇褰掑礉瀹€鈧埀顒佸嚬閸撴繈濡甸幇顓炵窞闁归偊鍘奸埀顒€娼￠弻銊╁籍閳ь剟宕曞畷鍥╀笉?/ EV 濠电姷鏁告慨鎾晝閵夆晛鍨傞悹杞拌閻掔晫鈧厜鍋撻柛鏇ㄥ墮閸撴娊姊虹紒妯活棃妞ゃ儲鎹囧鑸电鐎ｎ偆鍘甸梺璇″幗鐢帡宕濋妷褏纾肩紓浣诡焽婢х敻鏌＄仦鍊熷闁伙絾绻勯埀顒婄秵閸撴盯藝?---
    private CameraCaptureSession focusSession;
    private android.hardware.camera2.params.MeteringRectangle focusArea;
    private int focusGeneration;
    // An ordinary video tap holds AF only. A long press in either mode also requests AE lock.
    public interface FocusListener { void onFocus(boolean focused, boolean exposureLocked, String error); }
    private boolean requestAeHold, focusReported;
    private FocusListener heldFocus;
    private Float heldDistance;
    private boolean afLocked;
    private long focusStartFrame = Long.MAX_VALUE;
    private CaptureRequest focusReadback;
    private volatile float zoomRatio = 1f;
    private volatile int evIndex;
    /** 濠电姷鏁搁崑娑㈡偋閹炬剚鐒界憸蹇撐ｉ幇鏉跨闁绘劖娼欏鍧楁煟鎼搭垳绉甸柛瀣嚇钘濈憸鏃堝蓟濞戙垹绠崇€广儱娲ｇ憰鍡欑磽娴ｄ粙鍝洪柣鐔叉櫊楠炲啯绂掔€ｎ€晠鏌曢崼婵囩┛濠?DateTimeOriginal闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦?*/
    private long segmentStartWallMs;
    private CameraCharacteristics characteristics;
    /** EXIF/濠电姵顔栭崰妤勬懌濠电偛鍚嬮悷銉╂偩閻㈢绀冩い鏃囧亹閻撴垿姊虹粙鎸庢拱缂佸甯掗埢鎾诲醇閺囩啿鎷洪梺鍦帛鐢宕板Ο鑽ょ濠㈣埖绋撻悾鐢告煛娴ｅ摜效鐎?闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦濡炪倖宸婚崑鎾绘煕婵犲拋娼愰柡鍛版硾椤撳吋寰勬繝鍌滃綁濠电姰鍨煎▔娑滃闂佺顑嗛幑鍥х暦濡ゅ懎绀傚┑鍌氭啞椤庢牠姊?Camera2 闂傚倷鑳堕…鍫澝瑰璺虹婵炲棙鍨堕～?key闂?*/
    private final com.miuicam.recorder.watermark.ExifCollector exifCollector =
            new com.miuicam.recorder.watermark.ExifCollector();
    /** EV 缂傚倸鍊峰鎺旂矚閸洖鍨傞柛锔诲幗椤洟鏌嶉崫鍕櫤闁搞倖鍨块弻娑㈠箛閳轰礁顬夌紓浣鸿檸閸ㄥ爼寮婚妸銉㈡婵☆垳鍘ч·鈧繝鐢靛仩閸嬫劙寮繝姘疇?CONTROL_AE_COMPENSATION_RANGE闂傚倷鐒︾€笛呯矙閹次层劑鍩€椤掑倻纾奸梺顒€绉抽幉鍓р偓娈垮櫘閸ｏ綁骞冮埡鍛優妞ゆ劧绲鹃鍥⒒娴ｅ摜绉洪柡鍛板皺缁牊绗熼埀顒€鐣?0..0闂?*/
    private android.util.Range<Integer> evRange;

    /** 闂傚倷绀侀幉锟犳偡閿曞倵鈧箓宕堕鈧粈澶屸偓骞垮劚椤︿即宕甸幋锔界厱闁规壋鏅涙俊鐣岀磼缂併垹鐏﹂柡灞诲妼閳藉螣娓氼垱顔勭紓?UI 闂備浇宕垫慨鎶芥倿閿曞倸纾块柟鎯板Г閸嬧晠鏌熼鍡楃灱閸欏棝姊洪悷閭﹀殶闁稿鍋熺槐鐐哄礋椤栨稈鎷洪梺鍦帛鐢偟绮婚幎鑺ョ厓閻犲洤鐪伴崑銏犫攽?*/
    public float[] zoomRange() {
        CameraCharacteristics ch = characteristics;
        if (ch == null) {
            return new float[]{1f, 1f};
        }
        try {
            // API 30+ 闂傚倷绀侀幖顐︽偋閸℃蛋鍥ㄦ綇閳哄嫬小闁荤姵浜介崝宥夊礂濠婂嫨浜滈柡鍐ㄥ€告禍楣冩煟?ZOOM_RATIO_RANGE闂傚倷鐒︾€笛呯矙閹烘梻鐭欓柟鐑樺殮濞差亜閿ゆ俊銈傚亾缂侇偄绉归弻宥夊传閸曨偅娈查梺浼欑秮娴滃爼骞冪憴鍕闁荤喐婢樻慨銏狀渻閵堝繐鐦滈柛鎾跺枎閻ｇ兘鏁愭径妯绘櫆闂佸憡渚楅崰姘舵偩?maxDigitalZoom
            if (android.os.Build.VERSION.SDK_INT >= 30 && ratioOK) {
                android.util.Range<Float> r =
                        ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                if (r != null && r.getLower() != null && r.getUpper() != null) {
                    return new float[]{r.getLower(), r.getUpper()};
                }
            }
            Float max = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            if (max != null && max > 1f) {
                return new float[]{1f, max};
            }
        } catch (Throwable t) {
            Log.w(TAG, "zoomRange failed: " + t);
        }
        return new float[]{1f, 1f};
    }

    /** EV 缂傚倸鍊峰鎺旂矚閸洖鍨傞柛锔诲幗椤洟鏌嶉崫鍕櫤闁搞倖鍨块弻娑㈠箛閳轰礁顬夌紓?+ 濠电姵顔栭崰妤冪紦閸ф纾块柣銏㈩焾濮规煡姊洪鈧粔鐢稿疾椤掑嫭鍊堕柣鎰硾娴滃綊寮?UI 闂備浇宕垫慨鎶芥倿閿曞倸纾块柟鎯板Г閸嬧晠鏌熼鍡楃灱閸欏棝姊洪悷閭﹀殶闁稿鍋熺槐鐐哄礋椤栨稈鎷洪梺鍦帛鐢偟绮婚幎鑺ョ厓閻犲洦褰冮幃鎴犵磼鐎ｎ亶妲归柟顖涙婵偓闁抽敮鍋撻柡瀣墱缁辨挻鎷呴幓鎺嶅闂備礁鎲＄换鍌溾偓姘€鍥х；闁规儳澧庣粻鏃堟偠濞戞巻鍋撻崗鍛棜?*/
    public int[] evIndexRange() {
        android.util.Range<Integer> r = evRange;
        if (r == null || r.getLower() == null || r.getUpper() == null) {
            return new int[]{0, 0};
        }
        return new int[]{r.getLower(), r.getUpper()};
    }

    /** EV 濠电姵顔栭崰妤冪紦閸ф纾块柣銏㈩焾濮规煡姊洪鈧粔鐢稿疾椤掑嫭鐓曢柨鏃傜摂閺?缂傚倸鍊峰鎺旂矚閸洖鍨傞柛锔诲幗椤洟鏌嶉崫鍕櫤闁哄拋鍓欓…鍧楁嚋閻㈢偣鈧帞绱掗埀顒佸緞閹邦厾鍘搁梺鍛婂姦娴滄粍鐗庨梻浣芥〃缁讹繝宕抽敐澶屽祦闁归偊鍘芥刊鎾偡濞嗗繐顏存俊宸灦閺屸剝寰勯崱妯荤彆闂佸搫琚崝宀€鍙?1闂?*/
    public float evStep() {
        CameraCharacteristics ch = characteristics;
        if (ch == null) {
            return 1f;
        }
        try {
            android.util.Rational s =
                    ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
            if (s != null && s.getDenominator() != 0) {
                return (float) s.getNumerator() / s.getDenominator();
            }
        } catch (Throwable ignored) {
        }
        return 1f;
    }

    /** 闂備浇宕垫慨宕囩矆娴ｈ娅犲ù鐘差儐閸嬵亪鏌涢埄鍐槈闁活厽顨嗘穱濠囶敍濠婂啫浠樻繝纰樷偓鑼煓闁哄被鍔岄埥澶娢熼悡搴毇婵犵數濮崑鎾淬亜韫囨挻鍣介柍缁樻閹鏁愰崒娑欑彇濡炪倕绻楁ご鍝ユ崲濞戙垹绐楅幒鎶藉磹閵堝鍚归柣鎰摠閸欏繘鏌ｉ悢鍛婄凡闁逞屽墮濞尖€崇暦閹惰姤鍊婚柤鎭掑劚娴犳椽姊虹紒妯荤叆闁规祴鈧枼鏋嶉煫鍥ㄧ⊕閻撱儲绻涢幋鐏活亪銆冨▎鎴犵＜婵°倐鍋撴い锔炬暬瀵崵浠︾粵瀣倯闂佸憡渚楅崹铏緞閸曨剛绠鹃柡澶嬪灥閹垵菐閸ャ劍銇濋柟顖欑劍缁傛帞鈧綆鍋呭▍鏍ㄧ節閵忥絾纭鹃柣妤€鍟村畷?*/
    /**
     * Set the zoom ratio.
     *
     * <p>A ratio BELOW 1.0 cannot be produced by cropping -- a sensor cannot see
     * outside its own field of view. The only way to zoom out past 1x is to open
     * a WIDER LENS. So this method does two different things:
     *
     * <ul>
     *   <li>{@code ratio >= 1.0}: crop via {@code CONTROL_ZOOM_RATIO} (API 30+)
     *       or {@code SCALER_CROP_REGION} (fallback), as before.</li>
     *   <li>{@code ratio < 1.0}: ask {@link Caps#pickCameraForZoom} for the widest
     *       back camera. If it reports a real ultra-wide (hfov >= 80deg), reopen
     *       the session on that camera id and log the switch. If not, do nothing
     *       and log that the device has no ultra-wide -- a stop that silently
     *       does nothing would be a fake control.</li>
     * </ul>
     *
     * <p>Measured on thyme: main id=0 hfov 71.22deg (eq35 25.13mm), ultra-wide
     * id=3 hfov 95.78deg (eq35 16.27mm). The ratio between them is 16.27/25.13 =
     * 0.647, which is the 0.6x stop MIUI exposes.
     */
    public float currentZoomRatio() { return zoomRatio; }
    public boolean frontFacing() { return lensFacing == CameraCharacteristics.LENS_FACING_FRONT; }

    private volatile java.util.Map<String,Optics> optics=java.util.Collections.emptyMap();
    private volatile String primary;
    private volatile float baseZoom=1,desiredZoom=1;
    private volatile boolean lockVerified;
    private final java.util.Set<String> rejectedLocks=java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private volatile CameraCatalog catalog;
    private volatile String bound,lockTarget;
    private volatile boolean proScene;
    private String restoreId;
    private final java.util.Set<String> failed=new java.util.HashSet<>();
    private final java.util.concurrent.atomic.AtomicBoolean cancelCheck=new java.util.concurrent.atomic.AtomicBoolean();
    private Runnable initialOpen;
    private int stable,wrongLens;
    private long glAtStart,openedAt,awaitingResult;
    private final StreamTiming recordSensor=new StreamTiming("camera.recordSensor",true);
    private void sessionStarted(String prefix,long started){
        long now=android.os.SystemClock.elapsedRealtime();
        SessionStats.put(prefix+".configMs",now-started);
        SessionStats.put(prefix+".configToFirstResultMs",null);
        awaitingResult=now;
        Log.i(TAG,prefix+" configMs="+(now-started));
    }
    private boolean streamVerified;
    private String route(){return CameraCatalog.key(cameraId,bound);}
    private final LensRouter router=new LensRouter();
    private Size routeSize(){return videoMode?videoSize:jpegSize;}
    public float labelledZoom(Optics o){
        return lockTarget==null?LensRouter.stop(catalog,primary,o):o.base;
    }
    public boolean nativeStop(Optics o){
        if(frontFacing()||!o.back||o.logical||!o.imaging||o.base<=0||catalog==null)return false;
        Optics parent=optics.get(primary);
        if(recording&&lockTarget!=null)return o.id.equals(lockTarget);
        return parent!=null && parent.physical.contains(o.id) ||
                !recording&&!rejectedLocks.contains(o.id)&&LensRouter.path(catalog,o.id,videoMode,routeSize(),videoFps())!=null;
    }
    private String best(){
        if(catalog==null)return primary;
        for(String id:catalog.ranked(videoMode,proScene,selectedFormat==null?videoSize:selectedFormat.input,selectedVideoFps>0?selectedVideoFps:30))
            if(!failed.contains(id))return id;
        return catalog.reference!=null&&!failed.contains(catalog.reference)?catalog.reference:null;
    }
    private void disposeEndpoint(){
        ++cameraGeneration;lockVerified=false;streamVerified=false;
        if(session!=null){session.close();session=null;}
        if(device!=null){device.close();device=null;}
        closeStillReader();
    }
    private boolean serviceRetried;
    // A dead provider may leave no other candidate. Retry once per foreground lifetime,
    // only in preview. Never restart a take or retry a permission/device-in-use failure.
    private boolean retryProvider(int code){
        if(code!=CameraDevice.StateCallback.ERROR_CAMERA_DEVICE && code!=CameraDevice.StateCallback.ERROR_CAMERA_SERVICE)return false;
        if(recording||recorder!=null||cameraClosed||cancelCheck.get()||serviceRetried||lockTarget!=null||
                catalog==null||!catalog.listed.contains(cameraId))return false;
        serviceRetried=true;
        disposeEndpoint();
        final long token=cameraGeneration;
        SessionStats.trace("service.retry","route",route(),"code",code);
        setState(State.PREPARING);
        handler.postDelayed(()->{
            if(token!=cameraGeneration||cameraClosed||cancelCheck.get()||device!=null)return;
            try{
                // Recheck high rate before another high-rate take after a provider restart.
                if(videoMode&&videoFps()>=60)verifiedHighRate.remove(formatProbeKey);
                openCameraInternal(routeInfo(),initialOpen,false);
                if(videoMode&&selectedVideoFps<60)SessionStats.put("camera.retryRate",selectedVideoFps);
            }catch(Exception e){
                if(!recoverIndependentLens()){setState(State.IDLE);fail("相机服务尚未恢复",e);}
            }
        },1450);
        return true;
    }
    private boolean recoverIndependentLens(){
        if(cameraClosed||recording||catalog==null||cancelCheck.get())return false;
        String previous=route();
        SessionStats.put("camera.lastFailedRoute",previous);
        if(lockTarget!=null){
            rejectedLocks.add(lockTarget);
            catalog.invalidate(previous,"实际会话或镜头验证失败");
        }
        else if(cameraId!=null)failed.add(cameraId);
        String next=lockTarget!=null && restoreId!=null && !failed.contains(restoreId)?restoreId:best();
        SessionStats.event("入口失败 "+previous+"，回退 "+next,null);
        Log.w("REC_ENDPOINT","failure "+previous+" fallback "+next);
        disposeEndpoint();bound=null;lockTarget=null;
        if(next==null){setState(State.IDLE);return false;}
        primary=next;
        setState(State.IDLE);
        switchCamera(next);
        fail("当前镜头验证失败，正在恢复可用镜头",null);
        return true;
    }
    private void evidence(android.hardware.camera2.TotalCaptureResult r){
        observeOptics(r);
        if(streamVerified && lockTarget==null)return;
        boolean good=lockTarget==null||CameraCatalog.matches(r,optics.get(lockTarget),bound);
        if(good){stable++;wrongLens=0;}else{stable=0;wrongLens++;}
        if(wrongLens>=12 && lockTarget!=null){
            lockVerified=false;SessionStats.put("camera.locked",false);
            if(!recording&&!stillInFlight){recoverIndependentLens();return;}
        }
        if(streamVerified||stable<6||previewPipeline==null||previewPipeline.frameCount()-glAtStart<4)return;
        streamVerified=true;
        lockVerified=lockTarget!=null && catalog.ready(route(),videoMode);
        SessionStats.put("camera.locked",lockVerified);
        SessionStats.trace("stable","route",route(),"mode",proScene?"pro":"auto","video",videoMode,
                "size",String.valueOf(routeSize()),"bound",bound,"sensor",r.get(android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP),
                "gl",previewPipeline.inputs.last());
        SessionStats.put("session."+route()+".preview."+jpegSize,"PREVIEW_VERIFIED");
        SessionStats.put("camera.configToStableMs",android.os.SystemClock.elapsedRealtime()-openedAt);
        Log.i("REC_ENDPOINT","live "+route()+" lens="+lockTarget+" lock="+lockVerified+" focal="+
            (CameraCatalog.actual(r,bound)==null?null:CameraCatalog.actual(r,bound).get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH)));
        Listener l=listener;if(state==State.IDLE&&l!=null)l.onStateChanged(state);
    }
    private void watch(final long generation,final CameraCaptureSession expected){
        handler.postDelayed(()->{
            if(generation!=cameraGeneration||cameraClosed||recording||streamVerified||testingFps||stillInFlight||
                    (expected==null && session!=null)||
                    (expected!=null&&expected!=session))return;
            if(expected!=null&&retryPhoto())return;
            if(!recoverIndependentLens())fail("镜头首帧超时",null);
        },expected==null?8500:4800);
    }
    private boolean overrideOK,ratioOK,priorityOK;
    private long zoomSubmit,statsAt,controlLogAt,traceAt;
    private String previousObservation;
    private float lastRequestedZoom=Float.NaN;
    private boolean appliedPriority;
    private CaptureRequest lastZoomRequest;
    private int mismatch;
    private volatile String exposureStatus="";
    public String exposureStatus(){return exposureStatus;}
    public String primaryId(){return primary;}
    public java.util.Map<String,Optics> lenses(){return optics;}
    private volatile CameraCharacteristics activeOptics;
    private String observed;
    private int sameLens,missingLens;
    private void observeOptics(android.hardware.camera2.TotalCaptureResult r){
        if(lockTarget!=null||Build.VERSION.SDK_INT<28||frontFacing()||catalog==null)return;
        String id=LensRouter.actual(catalog,cameraId,null,r);
        Optics parent=optics.get(cameraId);
        if(id==null||parent==null||!parent.physical.contains(id)){
            if(++missingLens>=6&&observed!=null){
                activeOptics=null;observed=null;sameLens=0;SessionStats.put("camera.stablePhysical",null);
            }
            return;
        }
        missingLens=0;
        Optics lens=optics.get(id);
        if(lens==null)return;
        if(!id.equals(observed)){sameLens=0;observed=id;}
        if(++sameLens!=6)return;
        activeOptics=lens.info;
        SessionStats.put("camera.stablePhysical",id);
        SessionStats.put("camera.transition."+cameraId+"."+id,globalZoom());
        if(Math.abs(globalZoom()-1)<.01)SessionStats.put("camera.observedOneX."+cameraId,id);
        Log.i("REC_ENDPOINT","active "+cameraId+" / "+id+" at target "+globalZoom()+" focal="+r.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH));
        Listener l=listener;if(proScene&&l!=null)l.onLensCapabilitiesChanged();
    }
    public float globalZoom(){return zoomRatio*baseZoom;}
    public float[] globalRange(){
        float[] r=zoomRange();
        Optics logical=optics.get(primary);
        if(!frontFacing()&&!isRecording()&&logical!=null){
            float min=logical.min;
            for(Optics o:optics.values())if(o.base<min && nativeStop(o)
                    && LensRouter.path(catalog,o.id,videoMode,routeSize(),videoFps())!=null)min=o.base;
            return new float[]{min,logical.max};
        }
        return new float[]{r[0]*baseZoom,r[1]*baseZoom};
    }
    public boolean canMeter(){CameraCharacteristics c=characteristics;return c!=null&&
        c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)!=null&&c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)>0;}
    private final java.util.concurrent.atomic.AtomicBoolean zoomQueued=new java.util.concurrent.atomic.AtomicBoolean();
    private final StreamTiming sensorRate=new StreamTiming("camera.sensorFps");
    private final StreamTiming.Zoom trace=new StreamTiming.Zoom();
    private static final class ZoomIntent {
        final float value; final long touch,target;
        ZoomIntent(float value,long touch){this.value=value;this.touch=touch;target=android.os.SystemClock.uptimeMillis();}
    }
    private volatile ZoomIntent pendingZoom;
    private ZoomIntent applying;
    private boolean overriding;
    private final Runnable endZoom=()->{
        if(!overriding)return;
        overriding=false;
        if(!cameraClosed&&!this.stillInFlight&&!testingFps&&session!=null)applyControls();
    };
    private final Runnable submitZoom=this::pushZoom;
    private long nextZoomAt;
    private void pushZoom(){
        // Keep only the most recent gesture sample between camera submissions.
        // The first and last samples always get through. UI rendering stays on vsync.
        long now=android.os.SystemClock.uptimeMillis();
        boolean highRate=recording&&segmentFps>=60;
        if(highRate && now<nextZoomAt && handler.postAtTime(submitZoom,nextZoomAt))return;
        zoomQueued.set(false);
        if(cameraClosed || device==null || session==null||this.stillInFlight||testingFps)return;
        ZoomIntent intent=pendingZoom;
        if(intent==null)return;
        desiredZoom=intent.value;
        float[] range=zoomRange();
        zoomRatio=Math.max(range[0],Math.min(range[1],desiredZoom/baseZoom));
        if(zoomRatio==lastRequestedZoom)return;
        nextZoomAt=highRate?now+34:0;
        if(overrideOK && !highRate){
            overriding=true;handler.removeCallbacks(endZoom);handler.postDelayed(endZoom,330);
        }
        applying=intent;
        try{applyControls();}finally{applying=null;}
    }
    public void setZoomRatio(float ratio){setZoomRatio(ratio,0);}
    public void setZoomRatio(float ratio,long touch){
        if(!(ratio>0) || Float.isInfinite(ratio))return;
        pendingZoom=new ZoomIntent(ratio,touch);
        if(zoomQueued.compareAndSet(false,true))handler.post(submitZoom);
    }
    private void zoomResult(CaptureRequest request,android.hardware.camera2.TotalCaptureResult r){
        long now=android.os.SystemClock.elapsedRealtimeNanos();
        Long stamp=r.get(android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP);
        if(stamp!=null){
            sensorRate.frame(stamp);
            if(recording)recordSensor.frame(stamp);
            if(awaitingResult!=0){
                String prefix=recording?"video":"camera";
                long latency=android.os.SystemClock.elapsedRealtime()-awaitingResult;
                awaitingResult=0;
                SessionStats.put(prefix+".configToFirstResultMs",latency);
                Log.i(TAG,prefix+" configToFirstResultMs="+latency);
            }
        }
        android.hardware.camera2.CaptureResult actualFrame=CameraCatalog.actual(r,bound);
        Float actual=StreamTiming.local(actualFrame,ratioOK,characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE));
        trace.observe(request,r,actual,previewPipeline==null?0:previewPipeline.inputs.last());
        if(request==lastZoomRequest){
            lastZoomRequest=null;
            SessionStats.put("zoom.requestToFirstResultMs",(now-zoomSubmit)/1e6);
        }
        if(now-statsAt<200000000L)return;
        statsAt=now;
        if(!frontFacing()&&catalog!=null&&streamVerified){
            String actualLens=LensRouter.actual(catalog,cameraId,bound,r);
            SessionStats.put("camera.outputLens",actualLens);
            String next=router.decision(catalog,primary,route(),lockTarget,actualLens,desiredZoom,
                    videoMode,routeSize(),videoFps(),state==State.IDLE && !recording && recorder==null &&
                    !testingFps && !stillInFlight && heldFocus==null && !overriding,rejectedLocks);
            if(next!=null)change(primary,next.equals(primary)?null:next,true);
        }
        SessionStats.put("result.awbState",r.get(android.hardware.camera2.CaptureResult.CONTROL_AWB_STATE));
        SessionStats.put("result.transform",String.valueOf(r.get(android.hardware.camera2.CaptureResult.COLOR_CORRECTION_TRANSFORM)));
        SessionStats.put("request.wbK",proValues==null||proValues[3]==0?null:proValues[3]);
        SessionStats.put("preview.glNs",previewPipeline==null?null:previewPipeline.inputs.last());
        SessionStats.put("preview.filter",proFilter.toString());
        SessionStats.put("preview.dataSpace",previewPipeline==null?null:previewPipeline.previewDataSpace());
        SessionStats.put("preview.tone",tone!=null&&tone.active());
        SessionStats.put("zoom.target",desiredZoom);
        SessionStats.put("zoom.submitted",Float.isNaN(lastRequestedZoom)?null:lastRequestedZoom*baseZoom);
        SessionStats.put("zoom.sensorNs",r.get(android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP));
        if(Build.VERSION.SDK_INT>=34)SessionStats.put("zoom.overrideRequested",request.get(CaptureRequest.CONTROL_SETTINGS_OVERRIDE));
        SessionStats.put("zoom.frame",r.getFrameNumber());
        SessionStats.put("zoom.overrideAvailableNow",overrideOK);
        SessionStats.put("zoom.crop",String.valueOf(r.get(android.hardware.camera2.CaptureResult.SCALER_CROP_REGION)));
        SessionStats.put("zoom.applied",actual==null?null:actual*baseZoom);
        SessionStats.put("zoom.verifiedOutput",lockVerified?lockTarget:null);
        SessionStats.put("zoom.outputFocalMm",actualFrame==null?null:actualFrame.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH));
        SessionStats.put("zoom.local",actual);
        SessionStats.put("zoom.nativeEstimate",baseZoom);
        if(Build.VERSION.SDK_INT>=29)SessionStats.put("zoom.physicalId",r.get(android.hardware.camera2.CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID));
        if(Build.VERSION.SDK_INT>=34)SessionStats.put("zoom.overrideResult",r.get(android.hardware.camera2.CaptureResult.CONTROL_SETTINGS_OVERRIDE));
        Integer iso=r.get(android.hardware.camera2.CaptureResult.SENSOR_SENSITIVITY), wanted=request.get(CaptureRequest.SENSOR_SENSITIVITY);
        Long time=r.get(android.hardware.camera2.CaptureResult.SENSOR_EXPOSURE_TIME), shutter=request.get(CaptureRequest.SENSOR_EXPOSURE_TIME);
        SessionStats.put("result.iso",iso);SessionStats.put("result.exposureNs",time);
        SessionStats.put("result.focus",r.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE));
        SessionStats.put("result.ae",r.get(android.hardware.camera2.CaptureResult.CONTROL_AE_MODE));
        SessionStats.put("result.evSteps",r.get(android.hardware.camera2.CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION));
        SessionStats.put("result.af",r.get(android.hardware.camera2.CaptureResult.CONTROL_AF_MODE));
        SessionStats.put("result.awb",r.get(android.hardware.camera2.CaptureResult.CONTROL_AWB_MODE));
        SessionStats.put("request.awb",request.get(CaptureRequest.CONTROL_AWB_MODE));
        SessionStats.put("request.gains",String.valueOf(request.get(CaptureRequest.COLOR_CORRECTION_GAINS)));
        SessionStats.put("result.gains",String.valueOf(r.get(android.hardware.camera2.CaptureResult.COLOR_CORRECTION_GAINS)));
        SessionStats.put("result.physicalISO",actualFrame==null?null:actualFrame.get(android.hardware.camera2.CaptureResult.SENSOR_SENSITIVITY));
        SessionStats.put("result.physicalExposure",actualFrame==null?null:actualFrame.get(android.hardware.camera2.CaptureResult.SENSOR_EXPOSURE_TIME));
        SessionStats.put("request.iso",wanted);
        SessionStats.put("request.exposureNs",shutter);
        SessionStats.put("result.focalLengthMm",r.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH));
        SessionStats.put("result.aperture",r.get(android.hardware.camera2.CaptureResult.LENS_APERTURE));
        String observation=route()+"/"+(proScene?"pro":"auto")+(videoMode?" video":" photo")+"/"+recording+
                "/"+r.get(android.hardware.camera2.CaptureResult.CONTROL_AE_STATE)+"/"+r.get(android.hardware.camera2.CaptureResult.CONTROL_AWB_STATE);
        if(!observation.equals(previousObservation)||now-traceAt>5000000000L){
            previousObservation=observation;traceAt=now;
            SessionStats.trace("frame","route",route(),"mode",proScene?"pro":"auto","video",videoMode,"recording",recording,
                    "target",desiredZoom,"submitted",Float.isNaN(lastRequestedZoom)?null:lastRequestedZoom*baseZoom,
                    "actual",actual==null?null:actual*baseZoom,"sensorNs",stamp,"glNs",previewPipeline==null?null:previewPipeline.inputs.last(),
                    "active",Build.VERSION.SDK_INT>=29?r.get(android.hardware.camera2.CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID):null,
                    "mm",r.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH),"awb",r.get(android.hardware.camera2.CaptureResult.CONTROL_AWB_STATE),
                    "ae",r.get(android.hardware.camera2.CaptureResult.CONTROL_AE_STATE),"iso",iso,"ns",time,
                    "gains",String.valueOf(r.get(android.hardware.camera2.CaptureResult.COLOR_CORRECTION_GAINS)));
        }
        int[] v=proValues;
        boolean manual=v!=null&&(v[1]>0||v[2]>0);
        boolean wrong=manual && ((v[2]>0&&(wanted==null||iso==null||Math.abs(iso-v[2])>Math.max(2,v[2]*.06)))||
             (v[1]>0&&(shutter==null||time==null||Math.abs(time-shutter)>Math.max(100000,shutter*.05))));
        mismatch=wrong?mismatch+1:0;
        if(mismatch==4&&appliedPriority&&priorityOK){priorityOK=false;SessionStats.event("优先曝光未确认，回退手动组合",null);handler.post(this::applyControls);}
        exposureStatus=mismatch>=4?"曝光未确认 · 实测 ISO "+(iso==null?"—":iso)+" / "+(time==null?"—":time/1000+" μs"):
            manual && (v[1]==0||v[2]==0) && !appliedPriority?"兼容优先 · 按最近自动曝光估算":"";
        SessionStats.put("exposure.status",exposureStatus);
    }

    private android.hardware.camera2.CameraManager cameraManager() {
        return cm;
    }

    /**
     * Reopen the capture session on a different camera id.
     *
     * <p>{@code openCameraInternal} reads the {@link #cameraId} field, so setting
     * it before the call is what selects the new lens. The current device must be
     * closed first: a CameraManager will not hand out a second device while one
     * is open in the same process.
     *
     * <p>Refused while recording, because MediaRecorder is already bound to a
     * surface owned by the current session.
     */
    private void switchCamera(String newId){change(newId,null,false);}
    private void change(String newId,String target,boolean auto){
        final long generation=cameraGeneration;
        final ZoomIntent triggering=pendingZoom;
        if(isRecording()||cameraClosed)return;
        handler.post(()->{
            if(cameraClosed||state!=State.IDLE||testingFps||stillInFlight||recording||recorder!=null)return;
            if(auto&&(generation!=cameraGeneration||pendingZoom!=triggering||frontFacing()))return;
            String[] path=target==null?null:LensRouter.path(catalog,target,videoMode,routeSize(),videoFps());
            if(target!=null&&path==null)return;
            try{
                SessionStats.trace("change","from",route(),"to",path==null?newId:CameraCatalog.key(path[0],path[1]),"auto",auto,"zoom",desiredZoom);
                setState(State.PREPARING);
                handler.removeCallbacks(submitZoom);zoomQueued.set(false);
                if(!auto){proValues=null;evIndex=0;flashMode=FlashMode.OFF;}
                badPhotos.clear();
                if(lockTarget==null&&!frontFacing()&&cameraId!=null)restoreId=cameraId;
                disposeEndpoint();bound=null;lockTarget=target;
                clearFocus();
                cameraId=path==null?newId:path[0];
                bound=path==null?null:path[1];
                zoomRatio=auto?desiredZoom/(target==null?1:optics.get(target).base):1;
                CameraCharacteristics ch=routeInfo();
                openCameraInternal(ch,initialOpen,!auto);
            }catch(Exception e){
                Log.w("REC_ENDPOINT","switch",e);
                if(!recoverIndependentLens()){setState(State.IDLE);fail("镜头切换失败",e);}
            }
        });
    }
    public int currentEvIndex() { return evIndex; }

    public void setEvIndex(int idx) {
        evIndex = idx;
        handler.post(this::applyControls);
    }

    /**
     * 闂傚倷鑳堕、濠傗枖濞戙垺鏅濋柕鍫濇川缁€濠囨倵閿濆骸鏋涚紒鈧?zoom / EV 闂備礁婀遍崢褔鎮洪妸銉綎濠电姵鑹鹃弸渚€鏌曢崼婵愭Ц缂佲偓閸℃あ娑欙紣娴ｈ棄鍘″銈呯箰瀹曨剟鍩ユ径鎰闁告剬鍕闯婵＄偑鍊栧ú锕傚礈濞嗘劖娅忛梻浣侯焾閺堫剛绮欓幘璇茬劦妞ゆ帒顦悘锕傛煛鐏炶姤鍤囬柟顔规櫊瀹曪絾寰勭仦鐣岀▕婵犵數鍋為崹鍫曞箰閹间讲鈧箓宕奸妷銉у姦?     *
     * <p>婵犵數鍋為崹鍫曞箰閸洖纾归柡宓瞼鍔峰銈嗙墬缁秴鐣锋径瀣ㄤ簻闁哄秲鍎遍埀顒侇殘缁?
     * <ul>
     *   <li>API 30+ 婵?HAL 闂傚倷娴囬妴鈧柛瀣尰閵囧嫰寮介妸褉妲堥梺?{@code CONTROL_ZOOM_RATIO}闂傚倷鐒︾€笛呯矙閹烘埈娼╅柕濞垮剭濞差亜閿ゆ俊銈傚亾缂佺姵濞婇弻鏇熺珶椤栨艾顏繛鍫涘灲濮婅櫣绮欓崠鈥充紣缂備礁顦冲▔娑㈩敊韫囨梻闄勯柛娑橈攻濞呮牠鎮楅崗澶婁壕闂佸憡鍔栭崕鍐测枔瑜庣换娑㈠箣閻愬鍙嗗銈忛檮婢瑰棛鍒掗埡鍌滅瘈婵﹩鍓涢弻褔鏌ｉ姀鈺佺伇闁哥姵宀搁悰?/li>
     *   <li>闂傚倷绀侀幉锟犳偄椤掑倻涓嶉柟杈剧畱閸ㄥ倹銇勯弽顐沪闁绘帒顭烽弻宥堫檨闁告挾鍠庨悾?{@code SCALER_CROP_REGION}闂傚倷鐒︾€笛呯矙閹烘埈娼╅柕濞炬櫅閺嬩線鏌曢崼婵囧闁哥喐鍨甸湁闁挎繂娴傞悞鐐亜閵夈儲鍤囬柡宀嬬秮椤㈡ê鈽夊▎鎰絽闂備胶鍘ч幉鈩冪珶閸℃瑥鍨濋柛顭戝亜缁剁偤鎮楅敐搴′簼闁绘繐绻濆娲川婵犲嫭鍣銈庡幖濞差厼鐣峰┑鍡╁悑濠㈣泛谩?/li>
     * </ul>
     * 闂傚倸鍊风欢锟犲窗濞戞瑦鍙忛柕鍫濇啒閿濆绠瑰ù锝呮憸椤ρ冾渻閵堝棗鍧婇柛瀣尵缁?API闂傚倷鐒︾€笛呯矙閹寸偟闄勯柡鍐ㄥ€荤粻鏂款熆鐠虹儤婀伴悗?vendor tag闂?     */
    /**
     * Turn on lens shading correction.
     *
     * <h3>Why this is the real fix for the darkening</h3>
     * With no SHADING_MODE in the request, the camera runs with correction OFF,
     * so the raw lens falloff reaches the screen. Measured as a normalised radial
     * profile over the preview rectangle the falloff is:
     *
     * <pre>
     *   06 (uncorrected)  1.25 1.24 1.23 1.18 1.07 0.98 0.91 0.82 0.71 0.63
     *   MIUI (reference)  1.01 1.03 1.04 1.00 0.85 0.91 1.00 0.99 1.05 1.12
     * </pre>
     *
     * A monotonic 1.25 -> 0.63 falloff is exactly the signature of a lens whose
     * corner illumination is about half its centre value; MIUI is flat because it
     * corrects. Removing the shader's vignette term did not change this, because
     * the shader was never the cause of most of it.
     *
     * <p>HIGH_QUALITY is requested when the device advertises it, otherwise FAST.
     * Both keep the frame rate; only OFF leaves the falloff in place.
     */
    private void applyShadingMode(CaptureRequest.Builder b) {
        if (shadingMode == null) {
            return;
        }
        try {
            b.set(CaptureRequest.SHADING_MODE, shadingMode);
        } catch (Throwable t) {
            Log.w(TAG, "SHADING_MODE rejected, leaving default", t);
        }
    }

    /** Resolved shading mode for this device, or null when unsupported. */
    private Integer shadingMode;

    /**
     * Pick the best shading mode the device supports.
     *
     * @param ch characteristics of the camera being opened
     */
    private void resolveShadingMode(android.hardware.camera2.CameraCharacteristics ch) {
        shadingMode = null;
        try {
            int[] avail = ch.get(CameraCharacteristics.SHADING_AVAILABLE_MODES);
            if (avail == null || avail.length == 0) {
                Log.i(TAG, "shading: device reports no available modes");
                return;
            }
            boolean hq = false;
            boolean fast = false;
            for (int m : avail) {
                if (m == CaptureRequest.SHADING_MODE_HIGH_QUALITY) {
                    hq = true;
                }
                if (m == CaptureRequest.SHADING_MODE_FAST) {
                    fast = true;
                }
            }
            shadingMode = hq ? CaptureRequest.SHADING_MODE_HIGH_QUALITY
                    : (fast ? CaptureRequest.SHADING_MODE_FAST : null);
            StringBuilder sb = new StringBuilder();
            for (int m : avail) {
                sb.append(m).append(' ');
            }
            Log.i(TAG, "shading: available=[" + sb.toString().trim() + "] chosen="
                    + shadingMode);
        } catch (Throwable t) {
            Log.w(TAG, "shading mode probe failed", t);
        }
    }

    private volatile FlashMode flashMode = FlashMode.OFF;

    public boolean hasFlash() {
        CameraCharacteristics camera = characteristics;
        return camera != null && Boolean.TRUE.equals(camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
    }

    public boolean supportsFlashMode(FlashMode mode) {
        if (mode == FlashMode.OFF) return true;
        CameraCharacteristics camera = characteristics;
        if (camera == null || !Boolean.TRUE.equals(camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) return false;
        return mode != FlashMode.AUTO || (!manualExposure(camera) && supportsMode(
                camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES), CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH));
    }

    public boolean setFlashMode(FlashMode mode) {
        if (!supportsFlashMode(mode)) return false;
        if (flashMode != mode) {
            flashMode = mode;
            handler.post(this::applyControls);
        }
        return true;
    }

    private boolean manualExposure(CameraCharacteristics camera) {
        int[] values = proValues;
        return values != null && (values[1] > 0 || values[2] > 0)
                && camera.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE) != null
                && camera.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE) != null;
    }

    private void applyFlash(CaptureRequest.Builder request, CameraCharacteristics camera, boolean still) {
        if (camera == null || !Boolean.TRUE.equals(camera.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) return;
        FlashMode mode = flashMode;
        boolean torch = mode == FlashMode.TORCH || (!videoMode && mode == FlashMode.ON && still);
        request.set(CaptureRequest.FLASH_MODE,
                torch ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        if (videoMode) return;
        if (mode == FlashMode.AUTO
                && !Integer.valueOf(CaptureRequest.CONTROL_AE_MODE_OFF).equals(request.get(CaptureRequest.CONTROL_AE_MODE))
                && supportsMode(camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES),
                        CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH)) {
            request.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH);
        }
    }

    private volatile int[] proValues;
    private volatile int proMeter;
    private volatile LutEffect proFilter=LutEffect.ORIGINAL, segmentEffect=LutEffect.ORIGINAL;
    private volatile float proAspect=4f/3;
    public void setProAspect(float aspect){proAspect=aspect;}
    public void setProMeter(int meter){proMeter=meter;handler.post(this::applyControls);}

    public void setProFilter(LutEffect effect){
        proFilter=effect;
        SessionStats.put("preview.filter",effect.toString());
    }
    private int autoEv;
    private volatile long autoProduct = 100L * 10000000;
    private final CameraCaptureSession.CaptureCallback readback = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureStarted(CameraCaptureSession s, CaptureRequest request,
                                               long sensorNs, long frameNumber) {
            RecordingAudio audio = recordingAudio;
            if (!recording || s != session || audio == null || audio.clock.origin != 0
                    || request.getTag() != audio) return;
            long arrival = android.os.SystemClock.elapsedRealtimeNanos();
            Integer source = characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            boolean realtime = Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME).equals(source);
            long first = realtime && sensorNs >= recordingStartBoottime && sensorNs <= arrival ? sensorNs : arrival;
            audio.clock.origin = first;
            Log.i(TAG, "video anchor=" + first + " boottime, "
                    + (first == sensorNs ? "capture sensor" : "capture callback estimate")
                    + ", start delay ms=" + (first - recordingStartBoottime) / 1_000_000);
        }

        @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest request,
                android.hardware.camera2.TotalCaptureResult result) {
            if (s == session && heldFocus != null) readHeldFocus(s, request, result);
            if (tone!=null && tone.smart() && s==session && result.getFrameNumber()%6==0)
                com.miuicam.recorder.tone.SubjectHint.read(tone,result);
            if (bench != null && s == session)
                bench.frame(s, request, result, cameraId, recording, previewSize, videoSize,
                        stillReader != null, videoFilter != null, recording ? segmentFps : videoFps(),
                        previewPipeline == null ? 0 : previewPipeline.previewDataSpace());
            if (s == session && recording && reportVideoProcessing) {
                reportVideoProcessing = false;
                Log.i(TAG, "Recording ISP: tone=" + result.get(android.hardware.camera2.CaptureResult.TONEMAP_MODE)
                        + " EIS=" + result.get(android.hardware.camera2.CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE)
                        + " OIS=" + result.get(android.hardware.camera2.CaptureResult.LENS_OPTICAL_STABILIZATION_MODE));
            }
            if (s == session && qualityNoiseReductionSupported && videoMode
                    && selectedVideoFps == 60 && Integer.valueOf(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                            .equals(request.get(CaptureRequest.NOISE_REDUCTION_MODE))) {
                Long timestamp = result.get(android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP);
                if (timestamp != null) checkDetailFrameRate(timestamp, result.getFrameNumber());
            }
            if(s==session){zoomResult(request,result);evidence(result);}
            advanceFlashPrecapture(s, request, result);
            if (s != session) return;
            exifCollector.update(result);
            Integer iso=result.get(android.hardware.camera2.CaptureResult.SENSOR_SENSITIVITY);
            Long ns=result.get(android.hardware.camera2.CaptureResult.SENSOR_EXPOSURE_TIME);
            Integer ae=request.get(CaptureRequest.CONTROL_AE_MODE);
            if(iso!=null && ns!=null && (ae==null || ae!=CaptureRequest.CONTROL_AE_MODE_OFF)) {
                Integer actual=result.get(android.hardware.camera2.CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
                if (actual==null) actual=request.get(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION);
                autoEv=actual==null?0:actual;
                autoProduct=(long)iso*ns;
            }
        }
    };
    // HIGH_QUALITY can cost throughput on some ISPs. Measure sensor cadence on the
    // active stream and retain the camera template's denoiser if 60 fps is unsustainable.
    private void checkDetailFrameRate(long timestamp, long frame) {
        long elapsed = timestamp - qualityWindowStart;
        if (qualityWindowStart != 0 && elapsed < 1_000_000_000L) return;
        if (qualityWindowStart != 0 && elapsed < 2_000_000_000L) {
            double measuredFps = (frame - qualityFirstFrame) * 1e9 / elapsed;
            slowQualityWindows = measuredFps < 57 ? slowQualityWindows + 1 : 0;
            if (slowQualityWindows >= 2) {
                qualityNoiseReductionSupported = false;
                applyControls();
                Log.i(TAG, "60 fps detail: restored template denoising at " + measuredFps + " fps");
            }
        } else {
            slowQualityWindows = 0;
        }
        qualityWindowStart = timestamp;
        qualityFirstFrame = frame;
    }

    public CameraCharacteristics proCapabilities(){return characteristics;}
    public CameraCharacteristics physicalCapabilities(){return activeOptics;}
    public long measuredTime(){return exifCollector.exposureNs();}
    public int measuredIso(){return exifCollector.iso();}
    public void setProValues(int[] values){
        proValues=values==null?null:values.clone();
        handler.post(this::applyControls);
    }
    private void applyPro(CaptureRequest.Builder b,CameraCharacteristics ch,boolean still) {
        int[] v=proValues;
        if(v==null || ch==null)return;
        android.graphics.Rect sensor=ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        Integer regions=ch.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
        if(sensor!=null && regions!=null && regions>0){
            float fraction=proMeter==1?1f:proMeter==2?.10f:.55f;
            int w=Math.max(1,(int)(sensor.width()*fraction)),h=Math.max(1,(int)(sensor.height()*fraction));
            b.set(CaptureRequest.CONTROL_AE_REGIONS,new android.hardware.camera2.params.MeteringRectangle[]{
                new android.hardware.camera2.params.MeteringRectangle(sensor.centerX()-w/2,sensor.centerY()-h/2,w,h,1000)});
        }
        android.util.Range<Integer> ir=ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        android.util.Range<Long> tr=ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
        if((v[1]>0 || v[2]>0) && ir!=null && tr!=null){
            long product=PhotoWork.exposure(autoProduct,autoEv,v[0],evStep());
            Range<Integer> target = b.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE);
            int rate = videoMode ? (target == null ? selectedVideoFps : target.getUpper()) : fps;
            long period = 1_000_000_000L / Math.max(1, rate);
            long exposure = tr.clamp(v[1] > 0 ? v[1] * 1000L : product / ir.clamp(v[2]));
            if (videoMode) exposure = Math.max(tr.getLower(), Math.min(exposure, period));
            int iso = ir.clamp(v[2] > 0 ? v[2] : (int) Math.min(Integer.MAX_VALUE, product / Math.max(1L, exposure)));
            boolean nativePriority=false;
            if(Build.VERSION.SDK_INT>=36 && priorityOK && (v[1]==0||v[2]==0)){
                int mode=v[1]>0?CameraMetadata.CONTROL_AE_PRIORITY_MODE_SENSOR_EXPOSURE_TIME_PRIORITY:
                        CameraMetadata.CONTROL_AE_PRIORITY_MODE_SENSOR_SENSITIVITY_PRIORITY;
                if(Optics.contains(ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_PRIORITY_MODES),mode)){
                    b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
                    b.set(CaptureRequest.CONTROL_AE_PRIORITY_MODE,mode);
                    if(v[1]>0)b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,exposure);
                    else b.set(CaptureRequest.SENSOR_SENSITIVITY,iso);
                    nativePriority=true;
                }
            }
            if(!still)appliedPriority=nativePriority;
            if(!nativePriority){
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
                b.set(CaptureRequest.SENSOR_SENSITIVITY, iso);
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure);
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(exposure, period));
            }
        } else if(evRange!=null)b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,evRange.clamp(v[0]));
        if(v[3]>0){
            float k=v[3]/100f;
            float red=k<=66?255:(float)(329.7*Math.pow(k-60,-.1332));
            float green=k<=66?(float)(99.47*Math.log(k)-161.12):(float)(288.1*Math.pow(k-60,-.0755));
            float blue=k>=66?255:(float)(138.52*Math.log(Math.max(1,k-10))-305.04);
            b.set(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_OFF);
            b.set(CaptureRequest.COLOR_CORRECTION_MODE,CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX);
            b.set(CaptureRequest.COLOR_CORRECTION_GAINS,new android.hardware.camera2.params.RggbChannelVector(
                    Math.max(1,2*red/green),1,1,Math.max(1,2*blue/green)));
        }
        if(v[4]>=0){
            Float max=ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            if(max!=null){
                if(activeOptics!=null){
                    Float limit=activeOptics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
                    if(limit!=null)max=Math.min(max,limit);
                }
                b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF);
                b.set(CaptureRequest.LENS_FOCUS_DISTANCE,max*(100-v[4])/100f);
            }
        }
    }
    private void applyAntibanding(CaptureRequest.Builder builder, CameraCharacteristics camera) {
        int mode;
        switch (cameraSettings.get("camera.antibanding", "自动")) {
            case "关闭": mode = CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_OFF; break;
            case "50 Hz": mode = CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_50HZ; break;
            case "60 Hz": mode = CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_60HZ; break;
            default: mode = CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO;
        }
        if (supportsMode(camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_ANTIBANDING_MODES), mode)) {
            builder.set(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE, mode);
        }
    }

    private void applyControlsTo(CaptureRequest.Builder b) {
        applyControlsTo(b, false);
    }

    private void applyControlsTo(CaptureRequest.Builder b, boolean still) {
        try {
            if (b == null) {
                return;
            }
            CameraCharacteristics ch = characteristics;
            boolean applied = false;
            if (android.os.Build.VERSION.SDK_INT >= 30 && ch != null) {
                android.util.Range<Float> rr =
                        ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                if (rr != null && ratioOK) {
                    b.set(CaptureRequest.CONTROL_ZOOM_RATIO, rr.clamp(zoomRatio));
                    if(Build.VERSION.SDK_INT>=34 && overrideOK){
                        try{b.set(CaptureRequest.CONTROL_SETTINGS_OVERRIDE,!still&&!stillInFlight&&overriding?CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM:CameraMetadata.CONTROL_SETTINGS_OVERRIDE_OFF);}
                        catch(IllegalArgumentException unsupported){
                            overrideOK=false;
                            SessionStats.event("无法设置 Zoom Override，保留标准变焦",unsupported);
                        }
                    }
                    applied = true;
                }
            }
            if (!applied && ch != null) {
                android.graphics.Rect sensor =
                        ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                if (sensor != null && zoomRatio > 1.001f) {
                    int cw = (int) (sensor.width() / zoomRatio);
                    int chh = (int) (sensor.height() / zoomRatio);
                    int cx = sensor.centerX();
                    int cy = sensor.centerY();
                    android.graphics.Rect crop = new android.graphics.Rect(
                            cx - cw / 2, cy - chh / 2, cx + cw / 2, cy + chh / 2);
                    b.set(CaptureRequest.SCALER_CROP_REGION, crop);
                } else if (sensor != null) {
                    b.set(CaptureRequest.SCALER_CROP_REGION, sensor);
                }
            }
            android.util.Range<Integer> er = evRange;
            if (er != null && er.getLower() != null && er.getUpper() != null) {
                int v = Math.max(er.getLower(), Math.min(er.getUpper(), evIndex));
                b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, v);
            }
            if (ch != null) applyAntibanding(b, ch);
            applyPro(b,ch,still);
            applyFlash(b, ch, still);
            if (videoMode && ch != null) {
                applyVideoTone(b, ch);
                applyVideoStabilization(b, ch);
            }
            if (videoMode && selectedVideoFps == 60 && !"关闭".equals(detailMode())) {
                if (edgeOffSupported) b.set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_OFF);
                if (qualityNoiseReductionSupported)
                    b.set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
            }
        } catch (Throwable t) {
            SessionStats.event("部分相机参数未应用",t);
            Log.w(TAG, "applyControls failed: " + t);
        }
    }

    /** 闂傚倷鐒﹀鍨焽閸ф绀夌€光偓閳ь剛妲愰悙纰樺亾閿濆骸鏋涚紒鈧崼鈶╁亾楠炲灝鍔氭俊顐ｎ殕缁傛帒顫滈埀顒勫蓟濞戙垹绠抽柟瀵稿Т閻撶喖姊洪棃娑欘棞缂佸鎳撻悾宄邦潩閼哥數鍙嗛柣搴秵閸嬪棝宕㈤幇顓犵闁瑰鍋炵亸銊╂煕鐎ｎ偅灏扮紒缁樼洴瀹曢亶顢橀悩鐢垫闂備線娼荤徊浠嬪箟閳ユ剚鍤楅柛鏇ㄥ亽閸氬鏌涢顐簻婵炲牊褰冮埞鎴︻敊閻愵剙娈岄梺绋款儏閿曪箑危閹邦兘鏋庨柟閭﹀枓閺嬫牠鎮楅獮鍨姎妞わ富鍨伴埢宥夊閳垛晛浜鹃柣鎰嚀閳ь剚绋戦々濂稿Ω瑜庨～鏇㈡煙濞堝灝鏋熼悗姘缁绘繈宕归锝呮殫缂備讲鍋撻柛鈩冪⊕閻?*/
    public void focusAt(float x, float y, float viewAspect, float streamAspect, boolean holdExposure, FocusListener lock) {
        handler.post(() -> {
            CameraCharacteristics ch = characteristics;
            android.graphics.Rect sensor = ch == null ? null :
                    ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (sensor == null || session == null || testingFps || flashPulse != null) {
                if (lock != null) lock.onFocus(false, false, "相机正在切换，请稍后重试");
                return;
            }
            if (manualFocus()) {
                if (lock != null) lock.onFocus(false, false, "请先将专业对焦 F 调回自动");
                return;
            }
            if (lock != null && (!hasAfMode(CaptureRequest.CONTROL_AF_MODE_AUTO)
                    || !hasFocusRegions())) {
                lock.onFocus(false, false, "当前镜头不支持点按锁焦");
                return;
            }
            clearFocus();
            heldFocus = lock;
            requestAeHold = lock != null && holdExposure && !manualExposure(ch)
                    && Boolean.TRUE.equals(ch.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE));
            int rotation = requiredQuarterTurns() & 3;
            float displayAspect = rotation % 2 == 0 ? streamAspect : 1f/streamAspect;
            float u = .5f + (x-.5f)*Math.min(1f,viewAspect/displayAspect);
            float v = .5f + (y-.5f)*Math.min(1f,displayAspect/viewAspect);
            float sx = rotation==1 ? v : rotation==2 ? 1-u : rotation==3 ? 1-v : u;
            float sy = rotation==1 ? 1-u : rotation==2 ? 1-v : rotation==3 ? u : v;
            if(tone!=null)tone.tap(sx,sy,lock!=null);
            float z = android.os.Build.VERSION.SDK_INT >= 30 &&
                    ratioOK && ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)!=null ? 1f : Math.max(1f,zoomRatio);
            float w = Math.min(sensor.width(),sensor.height()*streamAspect)/z;
            float h = w/streamAspect;
            int side = Math.max(1,Math.round(Math.min(w,h)*.10f));
            int l = Math.max(sensor.left,Math.min(sensor.right-side,Math.round(sensor.exactCenterX()+(sx-.5f)*w-side/2f)));
            int t = Math.max(sensor.top,Math.min(sensor.bottom-side,Math.round(sensor.exactCenterY()+(sy-.5f)*h-side/2f)));
            applyControls(new android.hardware.camera2.params.MeteringRectangle(l,t,side,side,1000));
        });
    }

    private void applyControls() { applyControls(null); }
    private void applyControls(android.hardware.camera2.params.MeteringRectangle region) {
        CameraDevice d = device;
        CameraCaptureSession s = session;
        if (d == null || s == null || testingFps || (flashPulse != null && flashPulse.session == s)) {
            return;
        }
        try {
            int requestFps = recording ? segmentFps : videoFps();
            CaptureRequest.Builder b = createStreamRequest(d, recording, requestFps);
            if (previewSurface != null) {
                b.addTarget(previewSurface);
            }
            if (recording) {
                // 闂佽崵鍠愮划搴㈡櫠濡も偓鐓ら柡宥庡幖閺勩儲淇婇妶鍕厡闁崇粯姊归妵鍕箻鐎靛摜鐣奸梺浼欑畱缁夊綊骞冮悜钘夊嵆婵ê宕俊鑺ョ節?recorder surface 闂備焦鐪归崺鍕垂閻ｅ瞼纾芥慨妯夸含缁犳棃鏌涘畝鈧崑鐐哄疾椤掑嫭鍊堕柣鎰硾琚氶梺绋块閿曨亪寮诲☉銏犵闁规崘鍩栭崳銉х磽娴ｇ缍侀柛妤佸▕閻涱喖顓兼径濠勵啋闁诲孩绋掗…鍥礉閻戣姤鍋℃繝濠傛噹椤ｅ吋绻涢崣澶屽⒌鐎?
                Surface rs = recorderSurface;
                if (rs != null) {
                    b.addTarget(rs);
                }
            }
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AF_MODE,
                    continuousAf());
            applyShadingMode(b);
            applyControlsTo(b);
            if (region != null) focusArea = region;
            applyFocus(b, s, region != null);
            repeatStream(s, b);
            if(android.os.SystemClock.uptimeMillis()-controlLogAt>240){
                controlLogAt=android.os.SystemClock.uptimeMillis();
                Log.i(TAG, "controls applied: zoom=" + zoomRatio + " ev=" + evIndex
                    + " recording=" + recording);
            }
        } catch (Throwable t) {
            SessionStats.event("相机控制请求失败",t);
            Log.w(TAG, "applyControls request failed: " + t);
            if (heldFocus != null) failFocus("当前镜头无法锁焦");
        }
    }

    private boolean manualFocus() {
        int[] values = proValues;
        return values != null && values[4] >= 0;
    }

    private int continuousAf() {
        int preferred = videoMode ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                : CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        if (characteristics == null || hasAfMode(preferred)) return preferred;
        if (hasAfMode(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO))
            return CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO;
        if (hasAfMode(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE))
            return CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        return hasAfMode(CaptureRequest.CONTROL_AF_MODE_AUTO) ? CaptureRequest.CONTROL_AF_MODE_AUTO
                : CaptureRequest.CONTROL_AF_MODE_OFF;
    }

    private boolean hasAfMode(int mode) {
        int[] modes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (modes != null) for (int value : modes) if (mode == value) return true;
        return false;
    }

    private boolean hasFocusRegions() {
        Integer count = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
        return count != null && count > 0;
    }

    private void clearFocus() {
        if(tone!=null)tone.clear();
        ++focusGeneration;
        focusArea = null;
        focusSession = null;
        heldFocus = null;
        requestAeHold = false;
        focusReported = false;
        heldDistance = null;
        afLocked = false;
        focusStartFrame = Long.MAX_VALUE;
        focusReadback = null;
    }

    public void releaseFocus() {
        handler.post(() -> {
            if (focusArea == null && heldFocus == null) return;
            clearFocus();
            // Changing AF mode from AUTO or OFF to continuous resets the previous trigger.
            applyControls();
            Log.i(TAG, "tap focus released; recording=" + recording);
        });
    }

    private void failFocus(String reason) {
        FocusListener callback = heldFocus;
        clearFocus();
        if (callback != null) callback.onFocus(false, false, reason);
        handler.post(this::applyControls);
    }

    private void restoreHeldFocus(CaptureRequest.Builder b, CameraCaptureSession s) {
        if (heldFocus == null) return;
        try {
            applyFocus(b, s, false);
        } catch (CameraAccessException | RuntimeException ex) {
            Log.w(TAG, "Unable to restore held focus", ex);
            failFocus("切换后无法恢复锁焦，请重新点按");
        }
    }

    private void applyFocus(CaptureRequest.Builder b, CameraCaptureSession s, boolean start)
            throws CameraAccessException {
        if (focusArea == null || characteristics == null) return;
        if (manualFocus()) {
            if (heldFocus != null) failFocus(null);
            else clearFocus();
            return;
        }
        if (!start && focusSession != s) {
            if (heldFocus == null) { clearFocus(); return; }
            // An AUTO-only lens needs a new trigger after Camera2 rebuilds the session.
            start = heldDistance == null;
            Log.i(TAG, "restore held focus distance=" + heldDistance + " recording=" + recording);
        }
        focusSession = s;
        applyFocusSettings(b);
        if (heldDistance != null || !start) return;
        triggerFocus(b, s);
    }

    // Share the active focus point with the JPEG and flash preparation without starting a new scan.
    private void applyFocusSettings(CaptureRequest.Builder b) {
        if (focusArea == null || characteristics == null || manualFocus()) return;
        if (requestAeHold && afLocked && !manualExposure(characteristics))
            b.set(CaptureRequest.CONTROL_AE_LOCK, true);
        android.hardware.camera2.params.MeteringRectangle[] regions = {focusArea};
        Integer ae = characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
        if (ae != null && ae > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, regions);
        if (heldDistance != null) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, heldDistance);
            return;
        }
        if (hasFocusRegions()) b.set(CaptureRequest.CONTROL_AF_REGIONS, regions);
        if (hasAfMode(CaptureRequest.CONTROL_AF_MODE_AUTO)) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        }
    }

    private void triggerFocus(CaptureRequest.Builder b, CameraCaptureSession s) throws CameraAccessException {
        int generation = ++focusGeneration;
        afLocked = false;
        focusStartFrame = Long.MAX_VALUE;
        if (hasAfMode(CaptureRequest.CONTROL_AF_MODE_AUTO)) {
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
            CaptureRequest trigger = b.build();
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            s.capture(trigger, new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureStarted(CameraCaptureSession active, CaptureRequest req,
                        long timestamp, long frame) {
                    if (generation == focusGeneration && active == focusSession) focusStartFrame = frame;
                }
            }, handler);
        }
        Log.i(TAG, "tap focus " + focusArea + " lock=" + (heldFocus != null));
        handler.postDelayed(() -> {
            if (generation != focusGeneration || afLocked || s != session) return;
            if (heldFocus != null) failFocus("未能合焦，请点按轮廓清晰的位置");
            else { clearFocus(); applyControls(); }
        }, heldFocus == null ? 2200 : 3500);
    }

    private void repeatStream(CameraCaptureSession s, CaptureRequest.Builder builder) throws CameraAccessException {
        CaptureRequest request = builder.build();
        focusReadback = heldDistance != null ? request : null;
        try{
            long sent=android.os.SystemClock.uptimeMillis();
            s.setRepeatingRequest(request, readback, handler);
            if(applying!=null)trace.submitted(applying.touch,applying.target,sent,zoomRatio,request);
            if(!Float.isNaN(lastRequestedZoom)&&lastRequestedZoom!=zoomRatio){
                lastZoomRequest=request;zoomSubmit=android.os.SystemClock.elapsedRealtimeNanos();
            }
            lastRequestedZoom=zoomRatio;
        }catch(CameraAccessException|IllegalArgumentException e){
            if(Build.VERSION.SDK_INT<34||!overrideOK||!Integer.valueOf(CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM)
                    .equals(request.get(CaptureRequest.CONTROL_SETTINGS_OVERRIDE)))throw e;
            overrideOK=false;
            SessionStats.event("Zoom Override 请求失败，已关闭",e);
            builder.set(CaptureRequest.CONTROL_SETTINGS_OVERRIDE,null);
            repeatStream(s,builder);
        }
    }

    private void readHeldFocus(CameraCaptureSession s, CaptureRequest request,
                                android.hardware.camera2.TotalCaptureResult result) {
        if (focusSession != s || (!afLocked && result.getFrameNumber() < focusStartFrame)) return;
        if (afLocked) {
            if (requestAeHold && !focusReported && Boolean.TRUE.equals(request.get(CaptureRequest.CONTROL_AE_LOCK))
                    && Integer.valueOf(CameraMetadata.CONTROL_AE_STATE_LOCKED).equals(
                            result.get(android.hardware.camera2.CaptureResult.CONTROL_AE_STATE))) {
                reportFocus(true);
            }
            if (request == focusReadback) {
                focusReadback = null;
                Log.i(TAG, "focus readback distance=" + result.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE)
                        + " ev=" + result.get(android.hardware.camera2.CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION)
                        + " recording=" + recording);
            }
            return;
        }
        if (!Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_AUTO).equals(request.get(CaptureRequest.CONTROL_AF_MODE))) return;
        Integer state = result.get(android.hardware.camera2.CaptureResult.CONTROL_AF_STATE);
        if (state == null) return;
        if (state == CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) {
            failFocus("未能合焦，请点按轮廓清晰的位置");
            return;
        }
        if (state != CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED) return;
        afLocked = true;
        Float distance = result.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE);
        Float max = characteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        int[] caps = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (distance != null && max != null && max > 0 && distance >= 0 && distance <= max
                && hasAfMode(CaptureRequest.CONTROL_AF_MODE_OFF) && caps != null) {
            for (int capability : caps) {
                if (capability == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) {
                    heldDistance = distance;
                    break;
                }
            }
        }
        Log.i(TAG, "focus locked distance=" + distance + " manual=" + (heldDistance != null));
        // Never display AE/AF lock until the camera actually reports locked exposure.
        if (requestAeHold && !focusReported) {
            int generation = focusGeneration;
            handler.postDelayed(() -> {
                if (generation != focusGeneration || focusReported || heldFocus == null) return;
                requestAeHold = false;
                reportFocus(false);
                applyControls();
            }, 1200);
        } else if (!focusReported) reportFocus(false);
        if (heldDistance != null || requestAeHold) applyControls();
    }

    private void reportFocus(boolean exposureLocked) {
        if (heldFocus == null || focusReported) return;
        focusReported = true;
        heldFocus.onFocus(true, exposureLocked, null);
    }

    private Surface recorderSurface;
    private boolean segmentStamp,segmentGl;
    private String segmentLut;
    private final CapturePolicy.MediaClock mediaClock = new CapturePolicy.MediaClock();

    public long elapsedMediaMs() {
        return mediaClock.elapsed(android.os.SystemClock.elapsedRealtimeNanos()) / 1_000_000L;
    }

    public String recordingBusyReason() {
        return CapturePolicy.busy(finishThreadAlive, state == State.IDLE && !recording, testingFps);
    }

    public boolean canStartRecording() { return recordingBusyReason() == null; }

    private CaptureRequest.Builder createStreamRequest(CameraDevice camera, boolean forRecording, int rate)
            throws CameraAccessException {
        int template = forRecording || rate == 60 ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW;
        CaptureRequest.Builder request = camera.createCaptureRequest(template);
        if (forRecording) request.setTag(recordingAudio);
        request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, recordingRange(rate));
        return request;
    }

    // ==================================================================
    // 闂傚倷鐒﹂惇褰掑垂婵犳艾绐楅幖娣妼缁犵娀鏌ㄩ悢鍝勑㈢€瑰憡绻堥弻鏇熺節韫囨稒顎嶉梺?
    // ==================================================================

    public void open(boolean preferFront, final Runnable onOpened) {
        cancelCheck.set(false);
        handler.post(() -> {
            if(CameraCatalog.testing.get()){
                if(!cancelCheck.get())handler.postDelayed(()->{if(!cancelCheck.get())open(preferFront,onOpened);},150);
                return;
            }
            CameraCatalog.cameraBusy=true;
            cameraClosed = false;
            if (device != null) {
                if (onOpened != null) {
                    onOpened.run();
                }
                return;
            }
            setState(State.PREPARING);
            try {
                initialOpen=onOpened;
                serviceRetried=false;catalog=new CameraCatalog(app);optics=catalog.all;failed.clear();rejectedLocks.clear();
                primary=best();
                if(primary==null)primary=Caps.pickBackCameraId(cm);
                boolean firstOpen = cameraId == null;
                if(!firstOpen&&(!optics.containsKey(cameraId)||(!frontFacing()&&lockTarget==null)))cameraId=primary;
                if(lockTarget!=null&&!catalog.ready(route(),videoMode)){lockTarget=null;bound=null;cameraId=primary;zoomRatio=1;}
                if (firstOpen) {
                    cameraId = preferFront ? frontId() : null;
                    if (cameraId == null) cameraId = primary;
                }
                if (cameraId == null) {
                    setState(State.IDLE);fail("no usable camera", null);
                    return;
                }
                CameraCharacteristics ch = routeInfo();
                Log.i(TAG, "opening camera=" + cameraId);
                if (!workDir.exists() && !workDir.mkdirs()) {
                    Log.w(TAG, "workDir mkdirs failed: " + workDir);
                }
                if (firstOpen) {
                    String inventory = TakeSafety.inventory(workDir);
                    if (inventory != null) {
                        SessionStats.put("storage.recovery", inventory);
                        fail(inventory, null);
                    }
                }
                openCameraInternal(ch, onOpened, firstOpen);
            } catch (Throwable t) {
                if(!recoverIndependentLens()){setState(State.IDLE);fail("open failed", t);}
            }
        });
    }

    public String frontId(){
        for(Optics o:optics.values())if(o.direct&&Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT)
                .equals(o.info.get(CameraCharacteristics.LENS_FACING)))return o.id;
        return null;
    }
    private CameraCharacteristics routeInfo() throws CameraAccessException{
        String id=bound==null?cameraId:bound;
        Optics cached=optics.get(id);
        return cached==null?cm.getCameraCharacteristics(id):cached.info;
    }

    private static boolean supportsMode(int[] modes, int requested) {
        if (modes != null) {
            for (int mode : modes) if (mode == requested) return true;
        }
        return false;
    }

    private void openCameraInternal(CameraCharacteristics ch, final Runnable onOpened, boolean resetFps)
            throws CameraAccessException {
        router.reset();activeOptics=null;observed=null;sameLens=missingLens=0;
        SessionStats.put("camera.stablePhysical",null);
        characteristics = ch;
        Optics lens=optics.get(lockTarget);
        baseZoom=lens!=null&&lens.base>0?lens.base:1;
        openedAt=android.os.SystemClock.elapsedRealtime();
        overriding=false;handler.removeCallbacks(endZoom);sensorRate.reset();trace.reset();
        SessionStats.put("zoom.recent",null);
        streamVerified=false;stable=wrongLens=0;lockVerified=false;
        SessionStats.put("camera.route",route());
        SessionStats.trace("open","route",route(),"video",videoMode,"professional",proScene,"reset",resetFps);
        SessionStats.put(videoMode?"camera.lastVideo":"camera.lastPhoto",route());
        SessionStats.put("camera.requestMode",(proScene?"pro ":"auto ")+(videoMode?"video":"photo"));
        SessionStats.put("camera.locked",false);
        desiredZoom=zoomRatio*baseZoom;
        ratioOK=bound==null && Build.VERSION.SDK_INT>=30 && ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)!=null &&
                ch.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ZOOM_RATIO);
        float[] limits=zoomRange();
        zoomRatio=Math.max(limits[0],Math.min(zoomRatio,limits[1]));
        desiredZoom=zoomRatio*baseZoom;
        overrideOK=Build.VERSION.SDK_INT>=34 && ratioOK && ch.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_SETTINGS_OVERRIDE)
                && Optics.contains(ch.get(CameraCharacteristics.CONTROL_AVAILABLE_SETTINGS_OVERRIDES),CameraMetadata.CONTROL_SETTINGS_OVERRIDE_ZOOM);
        priorityOK=Build.VERSION.SDK_INT>=36 && ch.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_AE_PRIORITY_MODE)
             && (Optics.contains(ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_PRIORITY_MODES),CameraMetadata.CONTROL_AE_PRIORITY_MODE_SENSOR_EXPOSURE_TIME_PRIORITY)
              ||Optics.contains(ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_PRIORITY_MODES),CameraMetadata.CONTROL_AE_PRIORITY_MODE_SENSOR_SENSITIVITY_PRIORITY));
        exposureStatus="";mismatch=0;
        SessionStats.put("camera.id",cameraId);SessionStats.put("zoom.overrideSupported",overrideOK);
        lastRequestedZoom=Float.NaN;lastZoomRequest=null;
        SessionStats.put("zoom.physicalId",null);SessionStats.put("zoom.requestToFirstResultMs",null);
        if (bench != null) bench.capabilities(cm);
        testingFps = false;
        qualityWindowStart = 0;
        edgeOffSupported = supportsMode(ch.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES),
                CaptureRequest.EDGE_MODE_OFF);
        qualityNoiseReductionSupported = supportsMode(
                ch.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES),
                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY);
        evRange = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        resolveShadingMode(ch);
        autoEv=0;
        autoProduct=100L*10000000;
        exifCollector.loadStatic(ch);
        videoSize = Caps.pick1080p(ch);
        fps = pickFps(ch, 30);
        if (resetFps) {
            selectedVideoFps = fps;
            selectedFormat = null;
        }
        videoSizeW = videoSize.getWidth();
        videoSizeH = videoSize.getHeight();
        Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
        sensorOrientation = so != null ? so : 0;
        Integer lf = ch.get(CameraCharacteristics.LENS_FACING);
        lensFacing = lf != null ? lf : 1;
        displayRotationDeg = com.miuicam.recorder.engine.Caps.displayRotationDegrees(app);
        // 闂備礁鎼崐濠氬箠閹捐绠栨繝濠傛噺婵ジ鏌ㄥ☉妯侯伀闁哄棭鍓熼弻銊モ槈濞嗘帒顥濋悷婊勫Ω閸涱垯绗夊┑锛勫仜婢т粙顢旀潏銊х闁糕€崇箚閸嬫挾鈧湱濮撮悵顖炴⒑閻熸壆浠涢柟姝岊嚙铻為柍鍝勫閻も偓濠德板€曢鍥╃矆婢跺鈧帒顫濋鐙€鐏辩紓浣筋嚙缁夊爼骞冮幍顔绘勃闁绘劦鍓﹀Σ顖炴倵濞堝灝鏋撻柛瀣崌閺屾稖绠涢幘铏瘣濡炪倖娲﹂崳锝夊箖闄囬ˇ浼存煃?
        int applyRot = ((sensorOrientation - displayRotationDeg) + 360) % 360;
        boolean mirror = lensFacing == 0;
        Log.i(TAG, "orient: sensor=" + sensorOrientation + " display=" + displayRotationDeg
                + " apply=" + applyRot + " mirror=" + mirror);

        previewSize = pickPreviewSize(ch, videoSize);
        String mime = useHevc() ? "video/hevc" : "video/avc";
        formatProbeKey = route() + ":" + previewSize + ":" + mime;
        detectedFormats = VideoFormat.discover(ch, bound==null?cameraId:bound, previewSize, mime);
        boolean highRateVerified = verifiedHighRate.contains(formatProbeKey);
        formatProbePending = false;
        for (VideoFormat format : detectedFormats) {
            if (format.needsPreviewProbe && !highRateVerified) formatProbePending = true;
        }
        publishVideoFormats(highRateVerified);
        VideoFormat previous = selectedFormat;
        selectedFormat = null;
        if (previous != null) {
            for (VideoFormat candidate : formats) {
                if (candidate.size.equals(previous.size) && candidate.fps == previous.fps) {
                    applyVideoFormat(candidate);
                    break;
                }
            }
        }
        if(selectedFormat==null && videoMode && lockTarget!=null && previous!=null)
            throw new IllegalStateException("镜头不支持当前录像规格");
        if (selectedFormat == null) selectDefaultVideoFormat();
        if(previous!=null && videoMode && selectedFormat!=null &&
                (previous.fps!=selectedFormat.fps||!previous.size.equals(selectedFormat.size))){
            SessionStats.trace("spec.fallback","from",previous.toString(),"to",selectedFormat.toString());
            fail("镜头或会话发生变化，当前规格为 "+selectedFormat,null);
        }
        Log.i(TAG, "Recording formats for " + cameraId + ": " + formats);
        Log.i(TAG, "previewSize=" + previewSize);
        if (externalPreviewSurface != null) {
            // M3闂傚倷鐒︾€笛呯矙閹烘垹鏆嗛柟闂撮檷閳ь剙鍊块崺锟犲礃閳轰焦鐎梻浣稿閸嬫挾绱為埀顒佺箾?GL LUT 缂傚倸鍊烽懗鑸靛垔鐎靛憡顫曢柡鍥ュ灩閸氬綊骞栧ǎ顒€濡兼潻婵嬫⒑缁嬫寧婀扮紒顔肩Ф缁﹪寮婚妷锔惧幐闂佸壊鍋撶徊楣冾敂閻樺磭绠鹃柟缁樺笚閸嬨儲顨ラ悙鏉戞诞濠碉紕鍏樻俊姝岊槾闁绘劖娲熷娲川婵犲倻浠撮梺鍦拡閸嬪﹤鐣?GL 缂傚倸鍊烽懗鑸靛垔鐎靛憡顫曢柡鍥ュ灩閸氬綊骞栫划瑙勵潑闁搞倕鐗撻弻娑樷攽閸℃浠撮梺绋款儍閸旀垿寮?SurfaceTexture闂?
            if(previewPipeline!=null&&!previewPipeline.prepareInput(previewSize.getWidth(),previewSize.getHeight()))
                throw new IllegalStateException("预览输入未就绪");
            previewSurface = externalPreviewSurface;
            Log.i(TAG, "preview via GL LUT pipeline surface");
        } else if (previewTexture != null) {
            previewTexture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            previewSurface = new Surface(previewTexture);
        }
        final long generation = ++cameraGeneration;
        watch(generation,null);
        if (app.checkSelfPermission(android.Manifest.permission.CAMERA)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("未授予相机权限");
        }
        cm.openCamera(cameraId, new CameraDevice.StateCallback() {
            @Override
            public void onOpened(CameraDevice camera) {
                if (generation != cameraGeneration) {
                    camera.close();
                    return;
                }
                device = camera;
                SessionStats.put("camera.openMs",android.os.SystemClock.elapsedRealtime()-openedAt);
                Log.i(TAG, "camera opened: " + camera.getId());
                startPreviewSession(onOpened);
            }

            @Override
            public void onDisconnected(CameraDevice camera) {
                Log.w(TAG, "camera disconnected");
                camera.close();
                if (generation != cameraGeneration) return;
                device = null;
                if(recording){stopSegmentInternal("disconnect");fail("录像设备断开",null);return;}
                if(recorder!=null){cleanupRecorder();abortAudioTrack();}
                if(!recoverIndependentLens()){setState(State.IDLE);fail("camera disconnected",null);}
            }

            @Override
            public void onError(CameraDevice camera, int error) {
                SessionStats.event("CameraDevice 错误 "+error,null);
                Log.e(TAG, "camera error " + error);
                camera.close();
                if (generation != cameraGeneration) return;
                device = null;
                if(recording){stopSegmentInternal("camera_error");fail("录像设备异常",null);return;}
                if(recorder!=null){cleanupRecorder();abortAudioTrack();}
                if(retryProvider(error)||recoverIndependentLens())return;
                setState(State.IDLE);
                fail("camera error " + error, null);
            }
        }, handler);
    }

    /**
     * operatingMode guard (P4, from line 05's expensive lesson).
     *
     * <p>Line 05 found that an operatingMode in the 0x9000-0x9FFF range
     * (the ALGO_UP family) makes session creation fail when vendor tags are
     * unavailable: those modes expect a vendor-tag descriptor that a
     * user-installed app cannot see. The failure surfaces as an opaque
     * session-configure timeout, not a clear exception.
     *
     * <p>This guard logs the resolved value before every capture session and
     * forcibly overrides anything in that range back to 0 (normal). It is a
     * tripwire, not a feature: if it ever fires, something set a mode it
     * should not have.
     *
     * @return the operatingMode to actually use
     */
    private int guardOperatingMode(CameraCharacteristics ch, String where) {
        // Resolve from whatever the caller would have set. Today that is always
        // 0 (no operatingMode is ever requested anywhere in this line), so this
        // reads the constant and validates it. When someone adds a mode later,
        // this is the single place that decides whether it is allowed through.
        int mode = requestedOperatingMode;
        if (mode >= 0x9000 && mode <= 0x9FFF) {
            Log.w(TAG, "operatingMode=0x" + Integer.toHexString(mode)
                    + " is in ALGO_UP range (0x9000-0x9FFF) at " + where
                    + " -> forcing 0 (no vendor tags visible to user apps)");
            mode = 0;
        }
        Log.i(TAG, "operatingMode=0x" + Integer.toHexString(mode) + " (" + where + ")");
        return mode;
    }

    private void startPreviewSession(final Runnable onOpened) {
        if (cameraClosed || device == null) {
            return;
        }
        try {
            List<Surface> targets = new ArrayList<>();
            if (previewSurface != null) {
                targets.add(previewSurface);
            }
            // Keep the smaller video snapshot reader independent of photo preferences.
            final boolean videoSession=videoMode, professional=proScene;
            requestedPhoto=videoSession?null:preferredPhoto(professional);
            manualPhoto=requestedPhoto!=null && requestedPhoto.equals(photoChoices.get(photoKey(professional)));
            prepareStillReader(requestedPhoto==null?new Size(1440,1080):requestedPhoto,requestedPhoto!=null);
            if(stillReader==null&&retryPhoto())return;
            if(stillReader==null&&!videoSession){
                if(!recoverIndependentLens()){setState(State.IDLE);fail("当前镜头没有可用照片规格",null);}
                return;
            }
            if (stillReader != null) targets.add(stillReader.getSurface());
            guardOperatingMode(characteristics, "preview");
            final long configuring=android.os.SystemClock.elapsedRealtime();
            CameraCatalog.session(device,targets,bound, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (cameraClosed || s.getDevice() != device) {
                        s.close();
                        return;
                    }
                    // A mode change while Camera2 was configuring cannot reuse the old reader.
                    if(videoSession!=videoMode || (!videoSession && professional!=proScene)){
                        s.close();
                        startPreviewSession(onOpened);
                        return;
                    }
                    session = s;
                    try {
                        CaptureRequest.Builder b = createStreamRequest(device, false, videoFps());
                        if (previewSurface != null) {
                            b.addTarget(previewSurface);
                        }
                        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                        b.set(CaptureRequest.CONTROL_AF_MODE,
                                continuousAf());
                        applyControlsTo(b);
                        restoreHeldFocus(b, s);
                        // Capture ISO/exposure on every frame so EXIF and the
                        // watermark can use real AE values, not guesses.
                        repeatStream(s, b);
                        streamVerified=false;stable=wrongLens=0;lockVerified=false;
                        sessionStarted("camera",configuring);
                        openedAt=awaitingResult;
                        glAtStart=previewPipeline==null?0:previewPipeline.frameCount();
                        watch(cameraGeneration,s);
                        SessionStats.put("session."+route()+".preview."+jpegSize,"请求已提交，等待实际帧");
                        SessionStats.put("camera.locked",lockVerified);
                        SessionStats.put("preview",previewSize.toString());
                        setState(State.IDLE);
                        Log.i(TAG, "preview session configured");
                        if (onOpened != null) {
                            initialOpen=null;
                            onOpened.run();
                        }
                    } catch (Throwable t) {
                        if(!retryPhoto()&&!recoverIndependentLens())fail("preview request failed", t);
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    if (cameraClosed || s.getDevice() != device) return;
                    s.close();
                    if(!retryPhoto()&&!recoverIndependentLens())fail("preview session configure failed", null);
                }
            }, handler);
        } catch (Throwable t) {
            if(!retryPhoto()&&!recoverIndependentLens())fail("createCaptureSession failed", t);
        }
    }

    public void close() {
        cancelCheck.set(true);
        handler.post(() -> {
            cameraClosed = true;
            CameraCatalog.cameraBusy=false;
            wantsAudioPreview = false;
            stopAudioPreview();
            ++cameraGeneration;
            pausedState = false;
            testingFps = false;
            clearFocus();
            try {
                if (recording) {
                    stopSegmentInternal("close");
                } else if (recorder != null) {
                    // The record session may still be configuring.
                    cleanupRecorder();
                }
                abortAudioTrack();
                if (session != null) {
                    session.close();
                    session = null;
                }
                if (device != null) {
                    device.close();
                    device = null;
                }
                closeStillReader();
                if (previewSurface != null) {
                    // Do not release the external preview surface (owned by the GL pipeline).
                    if (previewSurface != externalPreviewSurface) {
                        previewSurface.release();
                    }
                    previewSurface = null;
                }
            } catch (Throwable t) {
                Log.w(TAG, "close failed: " + t);
            }
            setState(State.IDLE);
        });
    }

    /**
     * 闂佽崵鍠愮划宥嗗垔娴犲鏁嬬憸蹇涙嚍闁秴绠柤鎭掑劤閸樻帗绻濋悽闈浶㈤柛鐕佸灦瀵儼銇愰幒鎾跺帾?     *
     * <p>闂傚倷绶氬褍螞濞嗘挸绀夋俊顖濆吹閳瑰秵銇勯弽顐粶闂佽￥鍊濋弻鐔衡偓娑欘焽閹插潡鏌涚€ｎ偅宕屾鐐差儔閹亪鍩€椤掑嫬纾块柟瀛樼妇濡插牓鏌熺紒銏犵仩濞存粓绠栧铏圭磼濮楀棙鐣堕梺缁橆殔濡鏁?release 闂傚倸鍊烽悞锕併亹閸愵喗鍎楀〒姘ｅ亾闁?stopSegmentInternal 闂傚倷绀侀幉锟犳嚌閹灐褰掓倻閼恒儱浠у┑鐐村灟閸ㄥ湱绮?quitSafely 闂傚倷鑳堕崕鐢稿疾濞戙垹绠熼柍銉︽灱閺€锕傛煃瑜滈崜娑氭閹烘绠查柟閭﹀幘閵嗗﹪姊虹€圭媭鍤欓柕鍫熸倐瀵?     * 闂傚倷绀侀崥瀣熆濮椻偓閹崇喖顢涢悙鑼暫闁瑰吋鐣崹鐑樻叏濠婂牊鐓忓┑鐘茬箻濡绢喚绮?*闂傚倷绀侀幉锟犳偡鏉堚晝纾芥慨妯夸含閸楁岸鎮楀☉娆樼劷闁崇粯姊归妵鍕疀閹炬惌妫炲┑鐐茬墢婵妲?*闂傚倷鐒︾€笛呯矙閹存繐鑰挎い銈呯壗M_Finish闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦濡炪倖宸婚崑鎾绘煕婵犲倻绉烘い銏☆殔椤劑宕煎┑鍥хザ闂備線娼ч…鍫ュ磿瀹曞洨鐭撻柛褎顨嗛悡鐔兼煏婵炲灝鍔氭い蹇ｄ簼閵囧嫰寮捄銊т紘闂佽鍣崳锝夈€侀弴銏犵労闁告劑鍔嶉弫顏嗙磽閸屾艾鈧兘鎮為敃鍌涘仭闁靛鏅涚粻鏍箹濞ｎ剙鐏┑顔界矒閺屾洘绻涜閸燁垶鎮块崶鈺冪＝濞达絽澹婇崕蹇斻亜閹存繃鍤囨鐐插暙铻栭柛娑卞枟濞?     * 闂傚倷鑳堕崕鐢稿疾濞戙垹绠熼柍銉︽灱閺€锕傛煃瑜滈崜娑氭閹烘绠查柟閭﹀幘閵嗗﹪姊虹€圭媭鍤欓柕鍫熸倐瀵宕ㄩ弶鎴犲姦濡炪倖甯掔€氼剛绮堥崟顖涚厵妞ゆ挾鍠庨崸濠囨煕鐎ｎ偅灏扮紒瀣樀瀹曟岸銆傚锕檌ty 闂傚倸鍊风粈浣鸿姳闁秴纾婚柟鎯х摠閸欏繘鏌ㄥ┑鍡楊伃婵″墽鍏橀弻宥堫檨闁稿繑绋戦湁闁搞儮鏅滃畷鍙変繆椤栨繂浜归柣顓熺懇閹鏁愭惔鈥冲濠电偟鍘ч悥濂稿蓟濞戙垹唯鐟滃秵绂掗敃鍌涚厸?闂傚倷鑳堕崑銊╁磿閺屻儱钃熼柨鐔哄Т閻?闂傚倷绀侀幉锟犳嚌妤ｅ啯鍋嬮柟閭﹀墻閸ゅ牓鏌ｉ幋鐐嗘垶绂嶉妶鍡曠箚妞ゆ牗绻傞崥瑙勬叏婵犲洨鐣洪柡灞剧洴楠炲洭顢橀悩鍐叉珣闂備椒绱紞鍡涘礈閻旂厧鏋佺€广儱娲ｅ▽顏堟煙椤栧棗鎳嶅ù鐑芥⒒娴ｈ櫣甯涙い銊ユ噹鐓ら柕濞垮剭濞差亜閿ゆ俊銈傚亾缂佺姵濞婇弻鏇熷緞閸績鍋撻弽銊р枖闁靛繒濡撮悷閭︾叆闁告劏鏅╁Λ鎴︽⒑?     * 闂備浇宕甸崑鐐电矙韫囨稑绀夐幖娣妿瀹撲線鏌涢妷锝呭闁?闂佽崵鍠愮划搴㈡櫠濡も偓鐓ら柡宥庡幖閺勩儲淇婇妶鍕厡闁崇粯姊归妵鍕箻鐠虹儤鐎婚梺浼欑畱椤嘲顕ｉ崼鏇炵厸闁稿本绋撻崣鍡椻攽閻愭彃绾ч柣妤冨█瀵濡搁埡濠冩櫔闂佺硶鍓濋悷褔藝閻＄瘖IM 闂傚倸鍊烽悞锕併亹閸愨晝闄勯柡鍐ㄥ€婚崡姘舵倵濞戞瑯鐒介柍缁樻⒐閵囧嫯绠涢幘鏉戞闂佽瀵掗崰鏍箒闂佺粯顭堢亸娆撳春閿濆鐓曢煫鍥ㄦ瀭椤忓牆鐓濆ù鐘差儏閻掓椽鏌涢幇銊︽珖闁?闂傚倷鐒︾€笛呯矙閹存繐鑰? 闂傚倷绀侀幖顐﹀磹缁嬫５娲晝閸屾?闂?闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦?     *
     * <p>婵犵數鍎戠徊钘壝归崒鐐茬獥婵°倕鍟崗婊堟煕椤愶絾绀冮柡鍜佸墯閹便劌鈹戦崼銏犫拸lease 闂傚倷绀侀幖顐﹀疮椤栫偛纾块柤娴嬫杹閸嬫挸顫濋妷銉т紙閻庤娲滈崗妯讳繆閹间礁唯鐟滃繐宕楅梻鍌欑閹诧紕鏁悢纰辨晩闁归偊鍠楅～鏇熺節闂堟侗鍎忛悷娆欑畵閹﹢鎮欐担鍐╊€楅梺鍛婃煥鐎氼喚妲愰幒鎴旀婵妫欑瑧闂備浇顕栭崰鏍偓娑掓櫅椤洭顢旈崼婢晝鎲稿鍛灁闁绘鏁哥壕濂告倵閿濆簼鎲鹃柛搴㈠姇閳规垿鍨鹃搹顐㈡殘濠电偠澹堥褔鍩㈡惔銏″劅闁挎繂绨肩槐妯荤節閻㈤潧浠滈柣妤佹尭椤洩顦归挊婵嬫煃閸濆嫭鍣洪柛瀣█閺屾盯鍩勯崘鐐暭闂佸搫妫欏畝鎼佸蓟閵娿儮妲堟俊顖滃帶椤も偓婵犵數鍋為幑渚€宕洪弽褜鍤?8 缂傚倸鍊风粈渚€藝閹殿喗鏆滄い蹇撴椤洘鎱ㄥΟ鍨厫闁?     * 闂傚倷绀侀幉锟犲礉閺囩姷鐭撶憸鐗堝笒閻掑灚銇勯幋锝嗩棄濞存粓绠栧娲川婵犲倻浼囧┑鐐叉嫅缁蹭粙婀佹繝銏ｅ煐閸旀洜鈧艾顦甸弻褑绠涢弴鐔锋畬濠电偛鐗忔慨椋庢閹烘柡鍋撻敐搴濇喚闁稿骸绉归弻宥堫檨闁告挻鐟╁畷鎰板箹娴ｇ懓浠奸梺缁樺姇閹碱偊鎯屽Δ浣典簻闁哄稁鍋勬禍褰掓煕鐎ｎ偅宕岄柛鈹惧亾濡炪倖甯掔€氼剛绮堥崟顖涚厽闁瑰浼濋鍕靛殨妞ゆ柨鐨峰Σ鍫ユ煙缂併垹鐏犲ù婊堢畺濮婅櫣绱掑Ο鍝勵潕濠电偛鎳岄崹璇参ｉ幇顑芥斀闁搞儮鏂侀弸娆撴⒑缂佹ɑ鐓ュ褍閰ｉ幃宄扳攽鐎ｎ偆鍘鹃梺鎯ф禋閸嬪嫰鎮樻繝鍐闁规惌鍘洪柇顖炴煙椤旇崵鐭欏┑鈩冩倐閺佸啴鍩€椤掑嫭鍋傞柡鍥╁Л閸嬫挾鎲撮崟顓熸啓闁诲繐绻戦悷褔宕氶幒妤侇€愰梺闈涙处閸旀瑥顕ｉ幘顔藉€锋い蹇撳缂傛捇姊绘担鍦菇闁告柨鐬奸埀顒佸嚬閸撶喎鐣烽鍌楀亾閻㈢數銆婇柛瀣崌閹兘骞嶉鐐闂?     */
    public void release() {
        cancelCheck.set(true);
        handler.post(() -> {
            cameraClosed = true;
            CameraCatalog.cameraBusy=false;
            wantsAudioPreview = false;
            stopAudioPreview();
            ++cameraGeneration;
            try {
                if (recording) {
                    stopSegmentInternal("release");
                    // 缂傚倸鍊烽悞锔剧矙閹次诲洭顢涢悙鑼暫闁瑰吋鐣崹鐑樻叏濠婂牊鐓忓┑鐐戝啫鏆為柣銈呮川缁辨挻鎷呴崜鎻掑壈濡炪倖鍨靛Λ婵嗩嚕椤愶箑鎹舵い鎾寸箘閸撱劑姊虹憴鍕姢闁硅櫕鍔楃划鍫ュ礈閸楁仐ux + 闂傚倷绀侀幉锟犳偡閿曞倸鍨傞柣銏㈡暩閸楁岸鏌ｉ幋锝呅撻柡鍜佸墮椤法鎹勯搹鐟邦暤闂? 缂傚倸鍊风粈渚€藝閹殿喗鏆滈柣鏃傚帶缁€鍐磽娴ｅ顏嗘?3 闂傚倷绀侀幉锛勬暜閹烘嚦娑樷攽鐎ｎ亞顔囬梺瑙勫礃閸╂牠锝為弴銏＄厽婵☆垱瀵ч悵顏嗙磽瀹ュ懐绠婚柡灞诲妼閳藉螣閻撳寒鏆梻浣圭湽閸婃洜鈧凹鍓熷﹢?900ms闂傚倷鐒︾€笛呯矙閹次诲洭顢橀姀鐘靛姦?
                    long deadline = System.currentTimeMillis() + 8000;
                    while (finishThreadAlive && System.currentTimeMillis() < deadline) {
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    Log.i(TAG, "release: waited for finish thread, alive=" + finishThreadAlive);
                }
            } catch (Throwable ignored) {
            }
            abortAudioTrack();
            try {
                if (session != null) {
                    session.close();
                    session = null;
                }
                if (device != null) {
                    device.close();
                    device = null;
                }
                closeStillReader();
                if (previewSurface != null) {
                    if (previewSurface != externalPreviewSurface) {
                        previewSurface.release();
                    }
                    previewSurface = null;
                }
            } catch (Throwable ignored) {
            }
            thread.quitSafely();
        });
    }

    // ==================================================================
    // 闂佽崵鍠愮划搴㈡櫠濡も偓鐓ら柡宥庡幖閺?    // ==================================================================

    public void startSegment(int landscapeDegrees, android.location.Location location) {
        LutEffect requested=proFilter;
        if (!handler.post(() -> startSegmentInternal(landscapeDegrees, location,requested)))
            fail("相机已关闭", null);
    }

    /**
     * 闂備浇宕垫慨宥夊幢濡灝鎮呯紓鍌欑劍濮婄懓顭囧▎鎾崇厺闁瑰墽绮ˉ鍫熺箾閹寸偞鐨戦崡蹇涙⒒娴ｅ憡鍟為悽顖滃枔缁辨瑦瀵奸弶鎴犲姦?     *
     * <p>婵犵绱曢崑鎴﹀磹閺囥垹绠规い鎰╁€涙慨铏亜閹惧崬鐏╅柛娆忥攻閵囧嫰寮介妸銉闂侀€炲苯澧柣妤佺矒閹偓妞ゅ繐鐗婇弲婊堟煠閹帒鍔氶柣銊ｅ灲濮?b>闂傚倷鑳堕…鍫㈡崲閹扮増鍋嬮柟鐗堟緲缁犳煡鏌ㄥ┑鍡╂Ч妞ゃ儱锕弻褑绠涢敐鍛敖闂佺粯鐗犳禍鍫曞蓟閻旈鏆嬮柟娈垮枙閾忓酣姊虹化鏇熸珔闁活剙銈搁獮鎰槼妞わ妇澧楅幆鏃堝灳閹绘帒顕ч梻鍌欑閹碱偊宕锔藉亯闁绘挸瀹☉銏犻敜婵°倐鍋撶紒?闂?闂傚倷绀侀幉锟犲礉閺囩姷鐭撶憸鐗堝笒閸?MediaRecorder闂傚倷鐒︾€笛呯矙閹达附鍋嬮柟鏉垮簻缂嶆牠鎮楅敐搴′壕缂?only闂?     * 闂?闂?recorder.start() 闂備浇宕垫慨宕囨濮樿翰鈧倿鏁傞崜褏鐣堕梺鍛婁緱閸ㄩ亶宕伴崱娑欑厱闁斥晛鍟╃欢閬嶆煛閸℃劕鍔﹂柟顔绢攰椤﹁銇勯妷锔藉磳鐎?/b>闂傚倷绶氬褍螞濡ゅ懎纾归柣锝呮湰瀹曟煡鏌″搴″箹闁告劏鍋撻梻浣哄亾閼归箖宕愭禒瀣厱闁割偅绺惧Σ鍫ユ煙閸喖鏆曟繛瀵稿厴閺岀喖鎯傞崫銉滈梺璇″枟閻熴劑濡甸幇鏉跨闁瑰瓨绻傜粻锝夋⒒娓氣偓濞艰崵鎷归悢鐓庣鐎广儱顦崹鍌涚節婵犲倸顏い鈺呮敱閵囧嫰骞掑鍥舵М濡炪們鍊撶欢姘潖濞差亜绠甸柟鐑樻⒒閸斿湱绱?     * 闂傚倷鑳堕…鍫ヮ敄閸涱垱宕查柟鍝勭Ф閺勫倿姊绘担鍛婂暈闁荤噥鍨跺畷褰掝敍濞戞凹娲搁梺鍦劋閺屻劑宕瑰┑瀣厱闁圭偓銇涢崑鎾绘煃瑜滈崜姘垛€﹂崶顒€绠栧ù鍏兼綑鍞梺闈涱槶閸婃妲愬鑸碘拺?     *
     * <p>MediaRecorder 濠电姵顔栭崰妤勬懌闂佺儵鍓濆ú婊堝箲閵忕姭鏋庨柟閭﹀枓閺嬫牠鎮楅獮鍨姎闁绘绮撳畷顖涙償閵婏腹鎷绘繝鐢靛Т閸燁偊鍩㈤弴鐔翠簻闁挎繂鐗婄涵楣冩煃?闂傚倷鑳堕崑銊╁磿閺屻儱钃熼柨鐔哄Т閻?闂傚倸鍊搁崐鎼佹晝閵堝鍋柛銉戝苯娈樺┑鐐叉▕娴滄粎绮堥崒鐐寸厪濠电偟鍋撳▍鍛存煕閺傝鍔﹂柡?remux 闂傚倷绀侀幉锟犲礉閺嶎厽鍋￠柕澶嗘櫅閻鏌涢埄鍐槈鏉?     */
    private void startSegmentInternal(int landscapeDegrees, android.location.Location location,LutEffect requested) {
        if (device == null) {
            fail("startSegment: camera not open", null);
            return;
        }
        if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            fail("未授权麦克风，仍可拍照，请授权后再录像", null);
            return;
        }
        if (!canStartRecording() || recorder != null) {
            String busy = recordingBusyReason();
            fail(busy == null ? "正在准备录像" : busy, null);
            return;
        }
        try {
            if(lockTarget!=null&&!lockVerified){fail("正在验证镜头，请稍候",null);return;}
            if (selectedFormat == null) {
                fail("当前镜头和编码格式没有可用的录像规格", null);
                return;
            }
            if (workDir.getUsableSpace() < SPACE_RESERVE * 2) {
                fail("存储空间不足，无法录像", null);
                return;
            }
            segmentFps = videoFps();
            boolean hevc = useHevc();
            int bitrate = VideoFormat.bitrateFor(videoSize, segmentFps);
            if (hevc && (Build.VERSION.SDK_INT < 24
                    || !VideoFormat.supportsEncoder("video/hevc", videoSize, segmentFps, bitrate))) {
                fail("当前分辨率和帧率不支持 HEVC，请调整录像规格或改用 H.264", null);
                return;
            }
            pausedState = false;
            int landscape = lensFacing == CameraCharacteristics.LENS_FACING_EXTERNAL
                    ? VideoOrientation.UNKNOWN : landscapeDegrees;
            recordingDevicePose = landscape;
            setState(State.PREPARING);
            segmentIndex++;
            segmentStartMs = System.currentTimeMillis();
            while (new File(workDir, "audio_" + segmentIndex + "_" + segmentStartMs + ".wav").exists()
                    || new File(workDir, "seg_" + segmentIndex + "_" + segmentStartMs + ".mp4").exists()
                    || new File(workDir, "mux_" + segmentIndex + "_" + segmentStartMs + ".mp4").exists()) segmentStartMs++;
            segmentVideo = new File(workDir, "seg_" + segmentIndex + "_"
                    + segmentStartMs + ".mp4");

            // ---- 1. 闂備浇宕垫慨宥夊川椤撶偛绠ｉ梻浣虹帛閹逛礁鈻斿☉銏犵厴闁告劦鍠栫粻娑㈡煕閹捐尪鍏屾い锔艰荡AC 婵犵數鍋炲娆撳触鐎ｎ喗鏅梻浣告啞钃遍柣鈺婂灦瀵偄顓奸崶锔藉媰闂佽姤锚椤︻垳娆㈤鐐╂斀闁绘劕寮堕敍鏃傜磼鏉堛劍绀嬮柡灞界墢閳ь剟娼ч幗婊呭婵傚憡鐓熼柡鍐ㄥ€哥敮鑸点亜閺傚尅韬柡灞剧缁犳盯骞欓崘銊ュ婵＄偑鍊戦崕鏌ュ箲閸ヮ剙鏋佺€广儱娲ｅ▽顏堟煠鐟欏嫬顥愰柟鍑ょ節濮婃椽宕楅崗鑲╁嚒闂佺娅曢敃銏犵暦濡も偓铻ｉ柤濮愬€愰弸鏍倵楠炲灝鍔氶柣妤佺矒瀵劍绂掔€ｎ偆鍘遍梺鍦劋閹搁箖骞婇崨瀛樼厱闁瑰濮靛▍鏇㈡煙閸欏灏︾€规洖宕埥澶嬫綇閵婏富鍟嶉梻?---
            startAudioTrack();

            // ---- 2. 闂備浇宕甸崰鎰版偡閵夈儙娑樷攽鐎ｃ劉鍋?only MediaRecorder ----
            recorder = new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(Build.VERSION.SDK_INT >= 24 && hevc
                    ? MediaRecorder.VideoEncoder.HEVC : MediaRecorder.VideoEncoder.H264);
            Log.i(TAG, "Video codec=" + (hevc ? "HEVC" : "H.264") + " " + videoSize + " @ " + segmentFps);
            recorder.setVideoSize(videoSize.getWidth(), videoSize.getHeight());
            int orientationHint = VideoOrientation.recorderHint(landscape, sensorOrientation,
                    lensFacing == CameraCharacteristics.LENS_FACING_FRONT, requiredQuarterTurns() * 90);
            recorder.setOrientationHint(orientationHint);
            if (location != null) recorder.setLocation((float) location.getLatitude(), (float) location.getLongitude());
            Log.i(TAG, "Recording orientation locked: landscape=" + landscape + " hint=" + orientationHint);
            recorder.setVideoFrameRate(segmentFps);
            recorder.setVideoEncodingBitRate(bitrate);
            recorder.setOutputFile(segmentVideo.getAbsolutePath());
            recorder.prepare();

            // Publish the configuration the top-bar readout shows, and prepare
            // the still-capture reader for the same stream size. Both are taken
            // from the same Size object, so "1080 - 30" can never describe a
            // different stream than the one being recorded.
            videoSizeW = videoSize.getWidth();
            videoSizeH = videoSize.getHeight();
            Size input=selectedFormat.input;
            prepareStillReader(input,false);
            SessionStats.put("video.input",input.toString());

            encoderSurface = recorder.getSurface();
            recorderSurface = encoderSurface;
            int detail = videoDetail();
            segmentEffect=proValues!=null?requested:LutEffect.ORIGINAL;
            String lut = segmentEffect.active()?segmentEffect.toString():null;
            boolean neutral = needsNeutralEncoder(hevc) || (bench != null && bench.testGl);
            VideoStamp stamp=recordingStamp(-orientationHint);
            segmentStamp=stamp!=null;
            segmentLut=lut;
            SessionStats.put("video.requestedLut",lut==null?"none":lut);
            SessionStats.put("video.appliedLut","not started");
            SessionStats.put("video.stamp",stamp!=null);
            SessionStats.put("video.recordSize",videoSizeW+"x"+videoSizeH);
            SessionStats.put("video.recordFps",segmentFps);
            SessionStats.put("video.recordCodec",hevc?"HEVC":"H.264");
            SessionStats.put("video.recordBitrate",bitrate);
            SessionStats.put("video.rotation",orientationHint);
            SessionStats.put("video.glMeanMs",null);SessionStats.put("video.glMaxMs",null);
            if (selectedFormat.cropped() || stamp!=null || detail != PreviewGlPipeline.DETAIL_OFF || lut != null || neutral || (tone!=null && tone.active())) {
                videoFilter = new com.miuicam.recorder.gl.PreviewGlPipeline(app);
                videoFilter.setTone(tone);
                videoFilter.setStamp(stamp);
                try {
                    Integer timeSource = characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
                    boolean realtime = timeSource != null && timeSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
                    recorderSurface = videoFilter.startEncoder(encoderSurface, videoSizeW, videoSizeH, input.getWidth(),input.getHeight(),detail, realtime, segmentEffect);
                    Log.i(TAG, "GL video: neutral=" + neutral + " detail=" + detail + " lut=" + lut);
                } catch (Exception e) {
                    videoFilter.stop();
                    videoFilter = null;
                    SessionStats.event("录像 GL 初始化失败",e);
                    if(lut!=null)throw new java.io.IOException(segmentEffect.cube!=null && segmentEffect.cube.size==65
                            ?"录像无法应用 65³ 表，请改选 33³":"专业录像滤镜启动失败，请更换规格",e);
                    if(selectedFormat.cropped())throw new java.io.IOException("当前画幅无法裁切，请更换录像规格",e);
                    if(stamp!=null)throw new java.io.IOException("录像水印不可用，请关闭水印后重试",e);
                    Log.w(TAG, "GL video unavailable; using direct encoder", e);
                    if(tone!=null && tone.active())tone.fail();
                }
            }
            SessionStats.put("video.pipeline",videoFilter==null?"Surface direct":"GL SDR");
            rebuildSessionForRecording(recorderSurface);
        } catch (Throwable t) {
            failRecordStart(t instanceof java.io.IOException && t.getMessage()!=null?t.getMessage():"录像启动失败", t);
        }
    }

    /** 闂備浇宕垫慨宥夊川椤撶偛绠ｉ梻浣虹帛閹逛線宕洪弽褜鐒芥い蹇撶墐閳ь剨绠撻獮鎺楀籍閸屾粌鐐奤AC 闂傚倷鑳堕崕鐢稿疾濠靛瑤澶愬箛闁附鏅梺缁橆殔閻楀棝顢氭潏銊ょ箚妞ゆ牗纰嶉幆鍫ユ偨椤栨ê鍔﹂柡灞诲妼閳藉鈻庨幋鏃€顫嶉梻渚€娼уú锕傚垂瑜版帒绠憸鐗堝笒鍞梺瀹狀潐閸庤櫕绂嶆ィ鍐╃厓鐟滄粓宕滃☉銏犵闁哄稁鍘介崵鎺楁煏閸繃鎼愰柣鎾寸娣囧﹪濡堕崶顭戜户缂備胶濮甸崹鍨暦閵忋倖鍋愰柟棰佺劍鏁堥梺鐟板悑閹矂宕归幎鐣屽祦闁靛繈鍊栭悡鏇㈡煙闁箑澧扮€涙繈姊洪棃娑欏闁搞劌缍婇獮蹇氥亹閹烘嚦銊╂煃鐟欏嫬鍔ゅù婊堢畺閺屽秷顧侀柛鎾寸洴閹偓妞ゅ繐鐗滈弫宥嗙節閸偄濮堢紓宥咃攻娣囧﹪顢曢妶鍜佹毉闂佸壊鐓堥崹鍫曞春閳?*/
    private static final class AudioBusy extends java.io.IOException {
        AudioBusy(String reason) { super(reason); }
    }

    private void startAudioTrack() throws java.io.IOException {
        stopAudioPreview();
        if (closingPreviewAudio != null && !closingPreviewAudio.await(1_800))
            throw new AudioBusy("预览麦克风尚未释放，请重试");
        closingPreviewAudio = null;
        File audio = new File(workDir, "audio_" + segmentIndex + "_" + segmentStartMs + ".wav");
        RecordingAudio capture = new RecordingAudio(app, cameraSettings, audio);
        capture.showEffectLevels(showEffectLevels);
        if (!capture.start()) throw new AudioBusy("上一段音频尚未释放");
        recordingAudio = capture;
    }

    private void checkRecordingSpace(File video, RecordingAudio audio) {
        if (!recording || segmentVideo != video || recordingAudio != audio) return;
        long free = workDir.getUsableSpace();
        long pcm = audio == null ? 0 : audio.file.length();
        long nextTwoCopies = 2L * (video.length() + pcm) + pcm
                + (audio != null && audio.renderEffects() ? pcm : 0);
        long pcmReserve = audio == null ? 0 : 6L * audio.format.bytesPerSecond;
        if (free - SPACE_RESERVE <= nextTwoCopies || pcm >= PcmFormat.MAX_DATA - pcmReserve) {
            fail("存储空间接近上限，正在结束并保存录像", null);
            stopSegmentInternal("storage_limit");
            return;
        }
        handler.postDelayed(() -> checkRecordingSpace(video, audio), 2000);
    }

    // The legacy BT.601 preview path can deliver below-black samples when paired with
    // a direct limited-range HD recorder. Let the existing OES consumer resolve its
    // input dataspace, with no LUT, range expansion or sharpening of our own.
    private boolean needsNeutralEncoder(boolean hevc) {
        if (Build.VERSION.SDK_INT < 33 || previewPipeline == null || characteristics == null
                || hevc || !videoMode || proValues != null || lensFacing != CameraCharacteristics.LENS_FACING_BACK
                || segmentFps != 30 || videoSizeW != 1920 || videoSizeH != 1080
                || !"系统默认".equals(cameraSettings.get("video.tone", "系统默认"))) return false;
        final int legacyBt601_625 = 0x102;
        return previewPipeline.previewDataSpace() == legacyBt601_625
                && Integer.valueOf(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3)
                        .equals(characteristics.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL));
    }

    private void rebuildSessionForRecording(final Surface recordSurface) {
        try {
            if (session != null) {
                session.close();
                session = null;
            }
            List<Surface> targets = new ArrayList<>();
            if (previewSurface != null) {
                targets.add(previewSurface);
            }
            targets.add(recordSurface);
            // Still-capture target. Added HERE, not opened on demand: a
            // CameraCaptureSession's outputs are fixed at creation, so grabbing a
            // frame mid-take requires the reader to have been a target all along.
            // Opening it lazily would mean tearing down and rebuilding the session
            // during recording, which drops video frames.
            if (stillReader != null) {
                targets.add(stillReader.getSurface());
            }

            guardOperatingMode(characteristics, "record");
            final long configuring=android.os.SystemClock.elapsedRealtime();
            CameraCatalog.session(device,targets,bound, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (cameraClosed || s.getDevice() != device) {
                        s.close();
                        return;
                    }
                    session = s;
                    try {
                        recorder.start();
                        recordingStartBoottime = android.os.SystemClock.elapsedRealtimeNanos();
                        mediaClock.start(recordingStartBoottime);
                        recording = true;
                        SessionStats.put("video.appliedLut",videoFilter!=null && segmentLut!=null ? segmentLut : "none");
                        SessionStats.put("session."+cameraId+".video."+videoSize+"@"+segmentFps,"会话已建立");
                        segmentGl=videoFilter!=null;
                        setState(State.RECORDING);
                        CaptureRequest.Builder b =
                                device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        if (previewSurface != null) {
                            b.addTarget(previewSurface);
                        }
                        b.addTarget(recordSurface);
                        b.setTag(recordingAudio);
                        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, recordingRange(segmentFps));
                        b.set(CaptureRequest.CONTROL_AF_MODE,
                                continuousAf());
                        if (!videoMode) applyVideoStabilization(b, characteristics);
                        applyControlsTo(b);
                        restoreHeldFocus(b, s);
                        qualityWindowStart = 0;
                        reportVideoProcessing = true;
                        repeatStream(s, b);
                        recordSensor.reset();
                        sessionStarted("video",configuring);
                        RecordingAudio audio = recordingAudio;
                        File video = segmentVideo;
                        handler.postDelayed(() -> checkRecordingSpace(video, audio), 2000);
                        Log.i(TAG, "recording started seg#" + segmentIndex
                                + " file=" + segmentVideo.getName());

                    } catch (Throwable t) {
                        failRecordStart("recorder.start failed", t);
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    if (cameraClosed || s.getDevice() != device) return;
                    SessionStats.event("录像会话创建失败"+(stillReader!=null?"，移除 JPEG 重试":""),null);
                    if (stillReader != null) {
                        s.close();
                        closeStillReader();
                        rebuildSessionForRecording(recordSurface);
                        return;
                    }
                    if(selectedFormat!=null && selectedFormat.cropped()){
                        s.close();
                        disableCombination();
                        failRecordStart("当前画幅会话不可用，请更换录像规格",null);
                        return;
                    }
                    if(segmentStamp){
                        s.close();
                        SessionStats.put("session."+cameraId+".stamp."+videoSize+"@"+segmentFps,"实际验证失败");
                        failRecordStart("当前录像规格无法合成水印，请关闭水印或更换规格",null);
                        return;
                    }
                    if (!CapturePolicy.directAllowed(segmentLut,selectedFormat!=null && selectedFormat.cropped(),segmentStamp)) {
                        s.close();
                        failRecordStart("该录像组合无法应用专业滤镜，请更换规格", null);
                        return;
                    }
                    if (videoFilter != null && device != null) {
                        s.close();
                        videoFilter.stop();
                        videoFilter = null;
                        recorderSurface = encoderSurface;
                        SessionStats.put("video.pipeline","Surface direct · GL 会话失败");
                        if(tone!=null && tone.active())tone.fail();
                        rebuildSessionForRecording(recorderSurface);
                        return;
                    }
                    s.close();
                    SessionStats.put("session."+cameraId+".video."+videoSize+"@"+segmentFps,"实际验证失败");
                    disableCombination();
                    failRecordStart("录像组合不可用", null);
                }
            }, handler);
        } catch (Throwable t) {
            failRecordStart("createRecordSession failed", t);
        }
    }

    private void failRecordStart(String message, Throwable error) {
        recording = false;
        cleanupRecorder();
        abortAudioTrack();
        if (device != null) {
            if (error instanceof AudioBusy) message = error.getMessage();
            else {
                selectDefaultVideoFormat();
                message += selectedFormat==null?"，暂无可用规格":"，已恢复默认录像规格";
            }
            startPreviewSession(null);
        }
        fail(message, error);
    }

    public void stopSegment() {
        handler.post(() -> stopSegmentInternal("user"));
    }

    /**
     * Read video and audio track durations out of a finished MP4.
     *
     * <p>{@link android.media.MediaExtractor} exposes exactly what ffprobe
     * reports as {@code stream.duration}: the per-track duration in the container
     * header. Using the platform API keeps the check running on-device, with no
     * external tool and no file copy.
     *
     * @return {@code [videoUs, audioUs]}, either element 0 when that track is
     *         absent, or null if the file could not be opened
     */
    private long[] readTrackDurationsUs(java.io.File file,VideoFormat expected,String key,CameraCatalog source) {
        android.media.MediaExtractor ex = new android.media.MediaExtractor();
        try {
            ex.setDataSource(file.getAbsolutePath());
            long videoUs = 0;
            long audioUs = 0;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                android.media.MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(android.media.MediaFormat.KEY_MIME);
                long durUs = 0;
                if (f.containsKey(android.media.MediaFormat.KEY_DURATION)) {
                    durUs = f.getLong(android.media.MediaFormat.KEY_DURATION);
                }
                if (mime == null) {
                    continue;
                }
                if (mime.startsWith("video/")) {
                    videoUs = durUs;
                    try{
                        ex.selectTrack(i);
                        long first=ex.getSampleTime(),last=first;
                        int count=0;
                        while(ex.getSampleTime()>=0&&count<240){
                            last=Math.max(last,ex.getSampleTime());count++;
                            if(!ex.advance())break;
                        }
                        if(count>1&&last>first){
                            double rate=(count-1)*1e6/(last-first);
                            SessionStats.put("output.videoPtsFpsFirst240",rate);
                            if(expected!=null && source!=null && count>=expected.fps &&
                                    f.containsKey("width")&&f.containsKey("height")){
                                boolean match=Math.abs(rate-expected.fps)<.05*expected.fps &&
                                        expected.size.getWidth()==f.getInteger("width")&&expected.size.getHeight()==f.getInteger("height");
                                source.saveRun(key,match,rate,count);
                                SessionStats.trace("mp4","key",key,"fps",rate,"frames",count,"formatMatch",match);
                            }
                        }
                        ex.unselectTrack(i);
                    }catch(RuntimeException e){SessionStats.event("成片帧率读取失败",e);}
                    if(f.containsKey("width")&&f.containsKey("height"))
                        SessionStats.put("output.video",mime+" "+f.getInteger("width")+"x"+f.getInteger("height")+" "+durUs+" us");
                } else if (mime.startsWith("audio/")) {
                    audioUs = durUs;
                    if(f.containsKey("sample-rate")&&f.containsKey("channel-count"))
                        SessionStats.put("output.audio",mime+" "+f.getInteger("sample-rate")+" Hz "+f.getInteger("channel-count")+" ch "+durUs+" us");
                }
            }
            if (videoUs == 0 && audioUs == 0) {
                return null;
            }
            return new long[]{videoUs, audioUs};
        } catch (Exception e) {
            Log.w(TAG, "readTrackDurationsUs failed", e);
            return null;
        } finally {
            try {
                ex.release();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Pause or resume the open take.
     *
     * <p>Uses the platform's own pause/resume on MediaRecorder, which keeps a
     * single continuous output file: the timeline simply stops advancing while
     * paused. This matters for the A/V criterion -- stopping and starting a new
     * segment would produce two files whose durations cannot be compared against
     * one audio track.
     *
     * <p>Audio is NOT paused through MediaRecorder (the audio path is a separate
     * WAV/AAudio sink), so the caller must also stop advancing the A/V clock;
     * that is handled at the Activity level where the timer lives.
     *
     * @param paused true to pause, false to resume
     */
    public void setPaused(boolean paused, Runnable complete) {
        final RecordingAudio owner = recordingAudio;
        if (!handler.post(() -> {
            try {
                if (owner != recordingAudio || paused == pausedState || Build.VERSION.SDK_INT < 24
                        || recorder == null || !recording) return;
                if (paused) recorder.pause(); else recorder.resume();
                long boundary = android.os.SystemClock.elapsedRealtimeNanos();
                mediaClock.pause(paused, boundary);
                recordSensor.pause(paused);
                if (videoFilter!=null) videoFilter.pauseTiming(paused);
                if (owner != null) {
                    if (paused) owner.clock.pause(boundary);
                    else owner.clock.resume(boundary);
                }
                pausedState = paused;
            } catch (Exception e) {
                fail(paused ? "暂停失败" : "恢复失败", e);
            } finally { complete.run(); }
        })) complete.run();
    }

    /** @return the camera id currently open, or null before the first open. */
    public String currentCameraId() {
        return cameraId;
    }

    /**
     * Short side of the recording stream in pixels.
     *
     * <p>Used for the "1080" in the top-right readout. Taken from the size the
     * recorder was actually configured with, not from a constant, so the label
     * cannot disagree with the file on disk.
     *
     * @return the short side in px, or 0 before recording has been configured
     */
    public int videoShortSide() {
        if (videoSizeW <= 0 || videoSizeH <= 0) {
            return 0;
        }
        return Math.min(videoSizeW, videoSizeH);
    }

    /**
     * Frame rate the recorder is configured with.
     *
     * @return fps, or 0 when unknown
     */
    public int videoFps() {
        return videoMode ? selectedVideoFps : fps;
    }

    public void setVideoMode(boolean enabled){setShootingMode(enabled,proScene);}
    public void setShootingMode(boolean enabled,boolean professional){
        if(videoMode==enabled&&proScene==professional)return;
        proScene=professional;
        videoMode = enabled;
        handler.post(() -> {
            clearFocus();
            if(device!=null)SessionStats.put(videoMode?"camera.lastVideo":"camera.lastPhoto",route());
            if(state==State.IDLE&&!recording&&device!=null&&!frontFacing()&&catalog!=null){
                String next=best();
                if(next!=null)primary=next;
                if(lockTarget==null && next!=null&&!next.equals(cameraId)){switchCamera(next);return;}
                if(lockTarget!=null&&!LensRouter.eligible(catalog,route(),videoMode,routeSize(),videoFps())){
                    change(primary,null,true);return;
                }
            }
            if(refreshPhotoReader())return;
            if (state == State.IDLE && !recording) applyControls();
        });
    }

    public boolean isTestingFps() { return testingFps; }

    public int videoDetail() {
        if (!videoMode || selectedVideoFps != 60) return PreviewGlPipeline.DETAIL_OFF;
        String mode = detailMode();
        if ("关闭".equals(mode)) return PreviewGlPipeline.DETAIL_OFF;
        return "轻度锐化".equals(mode) ? PreviewGlPipeline.DETAIL_SHARPEN : PreviewGlPipeline.DETAIL_NATURAL;
    }

    private String detailMode() { return cameraSettings.get("video.detailMode60", "自然"); }

    public void refreshCaptureSettings() {
        handler.post(() -> {
            if (state == State.IDLE && !testingFps) applyControls();
        });
    }

    private static final class FrameRateSample extends CameraCaptureSession.CaptureCallback {
        private long first, last;
        private int received, measured;

        @Override public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request,
                android.hardware.camera2.TotalCaptureResult frame) {
            Long ns = frame.get(android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP);
            // Discard frames during the exposure and timing transition from 30 to 60.
            if (ns == null || ++received <= 8) return;
            if (measured++ == 0) first = ns;
            last = ns;
        }

        double fps() {
            return measured >= 20 && last > first ? (measured - 1) * 1e9 / (last - first) : 0;
        }
    }

    private String formatKey(VideoFormat f){
        return formatProbeKey+":"+(proScene?"pro":"normal")+":"+f.input+">"+f.size+"@"+f.fps;
    }
    private final java.util.Set<String> failedFormats=new java.util.HashSet<>();
    private void disableCombination(){
        if(selectedFormat==null)return;
        failedFormats.add(formatKey(selectedFormat));
        SessionStats.put("session.failure."+formatKey(selectedFormat),"配置失败，本次会话隐藏");
        publishVideoFormats(verifiedHighRate.contains(formatProbeKey));
    }
    private void publishVideoFormats(boolean includeVerifiedHighRate) {
        List<VideoFormat> ready = new ArrayList<>();
        for (VideoFormat format : detectedFormats) {
            if ((!format.needsPreviewProbe || includeVerifiedHighRate)&&!failedFormats.contains(formatKey(format)))ready.add(format);
        }
        formats = java.util.Collections.unmodifiableList(ready);
    }

    private void applyVideoFormat(VideoFormat format) {
        selectedFormat = format;
        selectedVideoFps = format.fps;
        videoSize = format.size;
        videoSizeW = videoSize.getWidth();
        videoSizeH = videoSize.getHeight();
    }

    private void selectDefaultVideoFormat() {
        Size preferred = Caps.pick1080p(characteristics);
        VideoFormat best = null;
        long bestScore = Long.MAX_VALUE;
        for (VideoFormat candidate : formats) {
            long score = 100L * Math.abs(candidate.size.getHeight() - preferred.getHeight())
                    + Math.abs(candidate.fps - fps);
            if (score < bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        selectedFormat = null;
        if (best != null) {
            applyVideoFormat(best);
        } else {
            selectedVideoFps = fps;
            videoSize = preferred;
            videoSizeW = preferred.getWidth();
            videoSizeH = preferred.getHeight();
        }
    }

    public interface FormatListResult { void finished(List<VideoFormat> available); }

    public void resolveVideoFormats(FormatListResult result) {
        handler.post(() -> {
            if (!formatProbePending || testingFps || !videoMode || state != State.IDLE
                    || session == null || previewSurface == null) {
                result.finished(formats);
                return;
            }
            CameraCaptureSession current = session;
            String key = formatProbeKey;
            try {
                CaptureRequest.Builder b = createStreamRequest(device, false, 60);
                b.addTarget(previewSurface);
                applyControlsTo(b);
                if (heldFocus != null) applyFocus(b, current, false);
                FrameRateSample sample = new FrameRateSample();
                current.setRepeatingRequest(b.build(), sample, handler);
                testingFps = true;
                handler.postDelayed(() -> {
                    if (session != current || !key.equals(formatProbeKey)) {
                        testingFps=false;
                        result.finished(formats);
                        return;
                    }
                    testingFps = false;
                    boolean accepted = videoMode && state == State.IDLE && Math.abs(sample.fps() - 60) <= 3;
                    SessionStats.put("video.normal60Probe."+key,sample.fps());
                    if (accepted) verifiedHighRate.add(key);
                    formatProbePending = false;
                    publishVideoFormats(accepted);
                    if (selectedFormat == null) selectDefaultVideoFormat();
                    Log.i(TAG, "Normal 60 fps preview probe for " + key + ": " + sample.fps()
                            + " fps, accepted=" + accepted + ", formats=" + formats);
                    applyControls();
                    result.finished(formats);
                }, 1900);
            } catch (RuntimeException | CameraAccessException unsupported) {
                formatProbePending = false;
                applyControls();
                result.finished(formats);
            }
        });
    }

    public interface FpsSelection { void finished(boolean supported); }

    public void selectVideoFormat(VideoFormat choice, FpsSelection result) {
        handler.post(() -> {
            boolean accepted = formats.contains(choice) && !testingFps && videoMode
                    && state == State.IDLE && session != null && !recording && recorder == null;
            if (accepted) {
                SessionStats.trace("format","route",route(),"input",choice.input.toString(),"output",choice.toString());
                applyVideoFormat(choice);
                applyControls();
            }
            result.finished(accepted);
        });
    }

    /** Size the recorder streams at; 0 until the encoder is configured. */
    private int videoSizeW;
    private int videoSizeH;
    /** Frame rate the recorder streams at; 0 until configured. */

    // ------------------------------------------------------- still capture

    /**
     * Persistent ImageReader used to grab a JPEG while a take is running.
     *
     * <p>Created once with the recorder and reused for every still, because the
     * session's output list is immutable while it is open. Closed in
     * cleanupRecorder().
     */
    private android.media.ImageReader stillReader;
    private volatile Size jpegSize;
    // Camera-thread state. A manual selection only overrides this route and photo mode.
    private final java.util.Map<String,Size> photoChoices=new java.util.HashMap<>();
    private Size requestedPhoto;
    private boolean manualPhoto;
    private String photoKey(boolean pro){return route()+(pro?"/pro":"/photo");}
    private Size preferredPhoto(boolean pro){
        return PhotoLimits.preferred(availablePhotos(),photoChoices.get(photoKey(pro)));
    }

    private boolean refreshPhotoReader(){
        if(device==null || cameraClosed || state!=State.IDLE || recording || stillInFlight
                || session==null || testingFps)return false;
        Size wanted=videoMode?null:preferredPhoto(proScene);
        if(java.util.Objects.equals(wanted,requestedPhoto)){
            manualPhoto=wanted!=null && wanted.equals(photoChoices.get(photoKey(proScene)));
            return false;
        }
        setState(State.PREPARING);
        session.close();
        session=null;
        startPreviewSession(null);
        return true;
    }
    private final java.util.Set<Size> badPhotos=java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    public Size jpegSize(){return jpegSize;}
    public List<Size> photoSizes(){
        List<Size> out=availablePhotos();
        Size active=jpegSize;
        if(active!=null && out.isEmpty() && !badPhotos.contains(active))out.add(active);
        return out;
    }
    private List<Size> availablePhotos(){
        List<Size> out=new ArrayList<>();
        CameraCharacteristics c=characteristics;
        if(c!=null){
            android.hardware.camera2.params.StreamConfigurationMap m=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if(m!=null){
                addPhotoSizes(out,m.getOutputSizes(android.graphics.ImageFormat.JPEG));
                try{addPhotoSizes(out,m.getHighResolutionOutputSizes(android.graphics.ImageFormat.JPEG));}
                catch(IllegalArgumentException|UnsupportedOperationException ignored){}
            }
        }
        java.util.Collections.sort(out,(a,b)->PhotoLimits.compareArea(a.getWidth(),a.getHeight(),b.getWidth(),b.getHeight()));
        return out;
    }
    private void addPhotoSizes(List<Size> out,Size[] sizes){
        if(sizes==null)return;
        long heap=Runtime.getRuntime().maxMemory();
        for(Size size:sizes){
            if(size!=null && PhotoLimits.candidate(size.getWidth(),size.getHeight(),heap)
                    && !badPhotos.contains(size) && !out.contains(size))out.add(size);
        }
    }
    public void selectPhoto(Size size){
        handler.post(()->{
            if(cameraClosed||state!=State.IDLE||recording||stillInFlight||videoMode||size.equals(jpegSize)||!photoSizes().contains(size))return;
            setState(State.PREPARING);
            photoChoices.put(photoKey(proScene),size);
            if(session!=null){session.close();session=null;}
            startPreviewSession(null);
        });
    }
    private boolean retryPhoto(){
        Size failed=requestedPhoto;
        if(failed==null||videoMode||recording||cameraClosed||device==null||!badPhotos.add(failed))return false;
        if(session!=null){session.close();session=null;}
        SessionStats.put("session."+route()+".preview."+failed,"实际验证失败");
        if(failed.equals(photoChoices.get(photoKey(proScene))))photoChoices.remove(photoKey(proScene));
        setState(State.PREPARING);
        fail("照片规格 "+failed+" 不可用，正在切换可用规格",null);
        // Each retry excludes its failed size. Keep the initial open completion callback.
        startPreviewSession(initialOpen);
        return true;
    }
    private volatile long jpegPixels;
    public long photoPixels(){return jpegPixels;}

    /** Guard so a double tap cannot queue two captures. */
    private volatile boolean stillInFlight;
    private long stillRequestId;
    private StillCallback pendingStill;
    private boolean rejectUnidentifiedStill;
    private StillMetadata stillMetadata;

    private static final class StillMetadata {
        final long request, generation;
        final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        long expected, resultRequest, resultGeneration;
        Long time;
        StillMetadata(long request,long generation) { this.request=request; this.generation=generation; }
        void checkTimestamp(long stamp) {
            boolean matches = false;
            try {
                matches = ready.await(350, java.util.concurrent.TimeUnit.MILLISECONDS)
                        && PhotoWork.matches(request, resultRequest, generation, resultGeneration, stamp, time);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            SessionStats.put("photo.metadata",matches ? "timestamp matched" : "unknown");
        }
    }

    /** Photos use exact Camera2 sizes. Video snapshots retain nearest normal JPEG matching. */
    private void prepareStillReader(android.util.Size recordSize,boolean exactPhoto) {
        closeStillReader();
        if (characteristics == null || recordSize == null) {
            return;
        }
        try {
            android.hardware.camera2.params.StreamConfigurationMap map =
                    characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                return;
            }
            android.util.Size[] jpegSizes = map.getOutputSizes(android.graphics.ImageFormat.JPEG);
            if (jpegSizes == null || jpegSizes.length == 0) {
                Log.w(TAG, "still capture unavailable: no JPEG sizes");
                return;
            }
            Size best=recordSize;
            if(exactPhoto){
                if(!availablePhotos().contains(recordSize)){
                    Log.w(TAG,"JPEG absent on this route: "+recordSize);
                    return;
                }
            }else{
                // Video snapshots keep the old normal-stream policy. When no
                // filtered photo sizes exist, prefer a safe normal JPEG fallback.
                boolean fallback=!videoMode&&!recording;
                best=fallback?null:jpegSizes[0];
                long bestDelta=Long.MAX_VALUE;
                int rw=Math.min(recordSize.getWidth(),recordSize.getHeight());
                int rh=Math.max(recordSize.getWidth(),recordSize.getHeight());
                for(Size s:jpegSizes){
                    if(fallback){
                        long count=(long)s.getWidth()*s.getHeight();
                        if(badPhotos.contains(s)||count>Math.min(64000000L,Runtime.getRuntime().maxMemory()/8))continue;
                        if(best==null || count<(long)best.getWidth()*best.getHeight() && bestDelta==Long.MAX_VALUE)best=s;
                    }
                    int sw=Math.min(s.getWidth(),s.getHeight()),sh=Math.max(s.getWidth(),s.getHeight());
                    if((long)sw*rh!=(long)sh*rw)continue;
                    long delta=Math.abs(sw-rw)+Math.abs(sh-rh);
                    if(delta<bestDelta){bestDelta=delta;best=s;}
                }
            }
            if(best==null){Log.w(TAG,"No remaining safe normal JPEG");return;}
            SessionStats.put("camera.jpegInput",best.toString());
            SessionStats.put("camera.jpegManual",exactPhoto&&manualPhoto);
            SessionStats.put("camera.jpegPolicy",exactPhoto?(manualPhoto?"manual":"largestAvailable"):"nearestNormal");
            stillReader = android.media.ImageReader.newInstance(
                    best.getWidth(), best.getHeight(),
                    android.graphics.ImageFormat.JPEG, 2);
            jpegSize=best;
            jpegPixels=(long)best.getWidth()*best.getHeight();
            Log.i(TAG, "still reader: " + best.getWidth() + "x" + best.getHeight());
        } catch (Throwable t) {
            Log.w(TAG, "prepareStillReader failed", t);
        }
    }

    public interface StillCallback {
        void finished(File file);
    }

    private static final class FlashPrecapture {
        final CameraCaptureSession session;
        final CaptureRequest trigger, still;
        final long stillId;
        final StillCallback onDone;
        final boolean torchPulse;
        long triggerFrame = -1;
        boolean sawPrecapture;

        FlashPrecapture(CameraCaptureSession session, CaptureRequest trigger, CaptureRequest still,
                        long stillId, StillCallback onDone, boolean torchPulse) {
            this.session = session;
            this.trigger = trigger;
            this.still = still;
            this.stillId = stillId;
            this.onDone = onDone;
            this.torchPulse = torchPulse;
        }
    }

    private FlashPrecapture flashPrecapture;
    private FlashPrecapture flashPulse;

    private void advanceFlashPrecapture(CameraCaptureSession source, CaptureRequest request,
                                        android.hardware.camera2.TotalCaptureResult result) {
        FlashPrecapture pending = flashPrecapture;
        if (pending == null || pending.session != source) return;
        if (request == pending.trigger && pending.triggerFrame < 0) {
            pending.triggerFrame = result.getFrameNumber();
        }
        if (pending.triggerFrame < 0) return;
        Integer ae = result.get(android.hardware.camera2.CaptureResult.CONTROL_AE_STATE);
        long frames = result.getFrameNumber() - pending.triggerFrame;
        if (pending.torchPulse) {
            boolean manualExposure = Integer.valueOf(CaptureRequest.CONTROL_AE_MODE_OFF)
                    .equals(pending.still.get(CaptureRequest.CONTROL_AE_MODE));
            if (frames >= 6 && (manualExposure || (ae != null
                    && (ae == CameraMetadata.CONTROL_AE_STATE_CONVERGED
                    || ae == CameraMetadata.CONTROL_AE_STATE_LOCKED)))) {
                finishFlashPrecapture(pending);
            }
            return;
        }
        if (ae == null || ae == CameraMetadata.CONTROL_AE_STATE_PRECAPTURE
                || ae == CameraMetadata.CONTROL_AE_STATE_SEARCHING) {
            pending.sawPrecapture = pending.sawPrecapture || ae != null;
            return;
        }
        boolean ready = ae == CameraMetadata.CONTROL_AE_STATE_CONVERGED
                || ae == CameraMetadata.CONTROL_AE_STATE_FLASH_REQUIRED || ae == CameraMetadata.CONTROL_AE_STATE_LOCKED;
        if (ready && frames > 0 && (pending.sawPrecapture || frames >= 3)) {
            finishFlashPrecapture(pending);
        }
    }

    private void finishFlashPrecapture(FlashPrecapture pending) {
        if (flashPrecapture != pending) return;
        flashPrecapture = null;
        if (session != pending.session || !stillInFlight || stillRequestId != pending.stillId) {
            endFlashPulse(pending.stillId);
            return;
        }
        try {
            submitStill(pending.session, pending.still, pending.stillId, pending.onDone);
        } catch (CameraAccessException | RuntimeException ex) {
            Log.w(TAG, "Still capture failed after flash precapture", ex);
            failStill(pending.stillId, pending.onDone);
        }
    }

    private void captureStillRequest(CaptureRequest still, long requestId, StillCallback onDone)
            throws CameraAccessException {
        CameraCaptureSession active = session;
        Integer ae = still.get(CaptureRequest.CONTROL_AE_MODE);
        boolean torchPulse = !videoMode && flashMode == FlashMode.ON
                && Integer.valueOf(CaptureRequest.FLASH_MODE_TORCH).equals(still.get(CaptureRequest.FLASH_MODE));
        boolean automaticFlash = Integer.valueOf(CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH).equals(ae);
        if ((torchPulse || automaticFlash) && previewSurface != null) {
            CaptureRequest.Builder prepare = createStreamRequest(device, false, videoFps());
            prepare.addTarget(previewSurface);
            applyControlsTo(prepare);
            applyFocusSettings(prepare);
            prepare.set(CaptureRequest.CONTROL_AE_MODE, ae);
            if (torchPulse) {
                // Meter the scene under the same light the JPEG will use.
                prepare.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
            } else {
                prepare.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                        CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START);
            }
            FlashPrecapture pending = new FlashPrecapture(active, prepare.build(), still, requestId, onDone,
                    torchPulse);
            flashPrecapture = pending;
            try {
                if (torchPulse) {
                    flashPulse = pending;
                    active.setRepeatingRequest(pending.trigger, readback, handler);
                } else {
                    active.capture(pending.trigger, readback, handler);
                }
                handler.postDelayed(() -> finishFlashPrecapture(pending), torchPulse ? 1000 : 1400);
                return;
            } catch (CameraAccessException | RuntimeException ex) {
                flashPrecapture = null;
                if (torchPulse) {
                    endFlashPulse(requestId);
                    throw ex;
                }
                Log.w(TAG, "Flash precapture unavailable", ex);
            }
        }
        submitStill(active, still, requestId, onDone);
    }

    private void endFlashPulse(long requestId) {
        FlashPrecapture pulse = flashPulse;
        if (pulse == null || pulse.stillId != requestId) return;
        flashPulse = null;
        if (session == pulse.session) applyControls();
    }

    private void submitStill(CameraCaptureSession active, CaptureRequest request, long requestId,
                             StillCallback onDone) throws CameraAccessException {
        final StillMetadata meta = stillMetadata;
        active.capture(request, new CameraCaptureSession.CaptureCallback() {
            @Override public void onCaptureStarted(CameraCaptureSession s,CaptureRequest r,long time,long frame) {
                if (s==active && r==request && meta!=null && meta.request==requestId) meta.expected=time;
            }
            @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r,
                    android.hardware.camera2.TotalCaptureResult result) {
                if (s==active && r==request && meta!=null && meta.request==requestId && meta.generation==cameraGeneration) {
                    meta.time=result.get(android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP);
                    meta.resultRequest=requestId;
                    meta.resultGeneration=cameraGeneration;
                    meta.ready.countDown();
                }
                endFlashPulse(requestId);
                Log.i(TAG, "Still flash ae=" + r.get(CaptureRequest.CONTROL_AE_MODE)
                        + " mode=" + r.get(CaptureRequest.FLASH_MODE)
                        + " result=" + result.get(android.hardware.camera2.CaptureResult.FLASH_STATE));
            }

            @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest r,
                    android.hardware.camera2.CaptureFailure failure) {
                failStill(requestId, onDone);
            }

            @Override public void onCaptureSequenceAborted(CameraCaptureSession s, int sequenceId) {
                failStill(requestId, onDone);
            }
        }, handler);
    }

    private void failStill(long id, StillCallback onDone) { failStill(id,onDone,false); }

    private void failStill(long id, StillCallback onDone, boolean timedOut) {
        if (!stillInFlight || stillRequestId != id) return;
        stillInFlight = false;
        pendingStill = null;
        PhotoWork.cancel();
        flashPrecapture = null;
        endFlashPulse(id);
        if (stillReader != null) {
            rejectUnidentifiedStill = true;
            stillReader.setOnImageAvailableListener(reader -> {
                if (reader != stillReader || stillInFlight) return;
                try (android.media.Image ignored = reader.acquireLatestImage()) {
                    SessionStats.trace("jpeg.late","request",id);
                } catch (IllegalStateException closed) { SessionStats.event("JPEG reader closed",closed); }
            }, handler);
        }
        Log.w(TAG, "Still capture produced no JPEG");
        if(!timedOut&&!recording&&!videoMode&&requestedPhoto!=null&&requestedPhoto.equals(jpegSize))retryPhoto();
        if (onDone != null) onDone.finished(null);
    }

    private void closeStillReader() {
        if (stillInFlight) {
            stillInFlight = false;
            PhotoWork.cancel();
            StillCallback cancelled = pendingStill;
            pendingStill = null;
            if (cancelled != null) cancelled.finished(null);
        }
        flashPrecapture = null;
        flashPulse = null;
        if (stillReader != null) {
            try {
                stillReader.close();
            } catch (Throwable ignored) {
            }
            stillReader = null;
            rejectUnidentifiedStill = false;
            jpegPixels = 0;jpegSize=null;
        }
    }

    /**
     * Capture one still while recording, without interrupting the video.
     *
     * <p>Submit the still to the existing session. A photo using camera-managed
     * flash first gives the automatic exposure routine time to meter with the flash.
     * During recording the still request shares the ongoing video session.
     *
     * @param onDone called on the camera thread with the saved file, or null
     */
    public void captureStill(android.location.Location location,
            final StillCallback onDone) {
        // A recording snapshot retains its existing display-based metadata.
        captureStill(location,VideoOrientation.UNKNOWN,onDone);
    }

    public void captureStill(android.location.Location location, final int photoPose,
            final StillCallback onDone) {
        final LutEffect atShutter=recording?segmentEffect:proFilter;
        final PhotoStamp atShutterStamp = recording ? null
                : PhotoStamp.capture(app, cameraSettings, System.currentTimeMillis(), location);
        handler.post(() -> {
            if ((!recording && state != State.IDLE) || session == null || stillReader == null) {
                Log.w(TAG, "captureStill refused: recording=" + recording
                        + " session=" + (session != null)
                        + " reader=" + (stillReader != null));
                if (onDone != null) {
                    onDone.finished(null);
                }
                return;
            }
            if (stillInFlight) {
                Log.w(TAG, "captureStill ignored: previous capture still in flight");
                if (onDone != null) {
                    onDone.finished(null);
                }
                return;
            }
            if(lockTarget!=null&&!lockVerified){if(onDone!=null)onDone.finished(null);return;}
            if(overriding){handler.removeCallbacks(endZoom);endZoom.run();}
            if (!PhotoWork.reserve()) {
                fail("照片仍在处理，请稍后再拍",null);
                if (onDone!=null) onDone.finished(null);
                return;
            }
            stillInFlight = true;
            pendingStill = onDone;
            long requestId = ++stillRequestId;
            final StillMetadata meta = stillMetadata = new StillMetadata(requestId,cameraGeneration);
            final String photoRoute = route(), photoSize = String.valueOf(jpegSize);
            final boolean snapshot = recording, manual = !videoMode && manualPhoto;
            final long t0 = System.currentTimeMillis();
            try {
                final boolean professional=proValues!=null;
                final LutEffect filter=professional?atShutter:LutEffect.ORIGINAL;
            final com.miuicam.recorder.tone.ToneEngine.Frame photoTone=tone==null?null:tone.frame();
                final float aspect = !recording && !videoMode ? proAspect : 0;
                final PhotoStamp photoStamp = recording ? null : atShutterStamp;
                final boolean watermark = photoStamp != null;
                String quality=cameraSettings.get("photo.quality","高");
                final byte jpegQuality=(byte)("低".equals(quality)?75:"标准".equals(quality)?85:95);
                stillReader.setOnImageAvailableListener(reader -> {
                    if (!stillInFlight || requestId != stillRequestId || reader != stillReader) return;
                    final long stamp;
                    final byte[] jpeg;
                    try (android.media.Image img = reader.acquireNextImage()) {
                        if (img == null) return;
                        stamp = img.getTimestamp();
                        if (!PhotoWork.belongs(rejectUnidentifiedStill, meta.expected, stamp)) {
                            SessionStats.trace("jpeg.late","request",requestId);
                            return;
                        }
                        java.nio.ByteBuffer buf = img.getPlanes()[0].getBuffer();
                        if (buf.remaining()>PhotoWork.maxBytes(Runtime.getRuntime().maxMemory()))
                            throw new java.io.IOException("JPEG exceeds queue budget");
                        jpeg = new byte[buf.remaining()];
                        buf.get(jpeg);
                    } catch (Exception | OutOfMemoryError error) {
                        Log.e(TAG,"JPEG copy failed",error);
                        failStill(requestId,onDone,true);
                        return;
                    }
                    rejectUnidentifiedStill=false;
                    stillInFlight=false;
                    pendingStill=null;
                    reader.setOnImageAvailableListener(null,null);
                    endFlashPulse(requestId);
                    PhotoWork.submit(() -> {
                        File out = null;
                        try {
                            out = File.createTempFile("still_" + t0 + "_", ".jpg", workDir);
                            meta.checkTimestamp(stamp);
                            SessionStats.trace("jpeg.path","pro",professional,"filter",filter.toString(),
                                    "ordinaryLutBaked",false,"request",requestId,"generation",meta.generation);
                            boolean cropPhoto = aspect > 0 && Math.abs(aspect - 4f / 3f) > .01f;
                        boolean styled=false;
                        if(photoTone!=null && photoTone.active()){
                            try{
                                ProFilter.write(app,jpeg,out,filter,jpegQuality,aspect,photoStamp,photoTone);
                                styled=true;
                            }catch(java.io.IOException|RuntimeException|OutOfMemoryError e){
                                Log.w(TAG,"ATE still fallback",e);
                                new android.os.Handler(android.os.Looper.getMainLooper()).post(()->android.widget.Toast.makeText(
                                    app,"照片影调不可用，已切换至原拍照处理",android.widget.Toast.LENGTH_SHORT).show());
                            }
                        }
                        if (!styled && (filter.active() || cropPhoto || watermark))
                            ProFilter.write(app,jpeg,out,filter,jpegQuality,aspect,photoStamp,null);
                        else if(!styled) try (java.io.FileOutputStream fos =
                                         new java.io.FileOutputStream(out)) {
                                fos.write(jpeg);
                            }
                            android.graphics.BitmapFactory.Options dims=new android.graphics.BitmapFactory.Options();
                            dims.inJustDecodeBounds=true;
                            android.graphics.BitmapFactory.decodeFile(out.getAbsolutePath(),dims);
                            if(dims.outWidth<=0||dims.outHeight<=0)throw new java.io.IOException("Invalid JPEG dimensions");
                            SessionStats.put("output.jpeg",dims.outWidth+"x"+dims.outHeight);
                            SessionStats.trace("jpeg","route",photoRoute,"input",photoSize,
                                    "actual",dims.outWidth+"x"+dims.outHeight,"manual",manual,
                                    "recording",snapshot,"aspect",aspect,"filter",filter.toString(),"tone",styled,"watermark",watermark);
                            Log.i(TAG,"JPEG output="+dims.outWidth+"x"+dims.outHeight+" tone="+styled+
                                    " filter="+filter+" watermark="+watermark);
                            Log.i(TAG, "still captured: " + out.getName()
                                    + " " + jpeg.length + "B in "
                                    + (System.currentTimeMillis() - t0) + "ms");
                        } catch (Exception | OutOfMemoryError | LinkageError error) {
                            Log.e(TAG,"JPEG processing failed",error);
                            out = null;
                            try {
                                File original = File.createTempFile("original_",".jpg",workDir);
                                try (java.io.FileOutputStream stream = new java.io.FileOutputStream(original)) {
                                    stream.write(jpeg);
                                }
                                fail("照片处理失败，原始 JPEG 已留在工作目录",null);
                            } catch (java.io.IOException copyFailure) {
                                Log.e(TAG,"Cannot preserve JPEG",copyFailure);
                            }
                        } finally {
                            if (onDone!=null) onDone.finished(out);
                        }
                    });
                    if (!recording) refreshPhotoReader();
                }, handler);

                CaptureRequest.Builder b =
                        device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                if (previewSurface != null) {
                    b.addTarget(previewSurface);
                }
                if (recording && recorderSurface != null) {
                    b.addTarget(recorderSurface);
                }
                if (location != null) b.set(CaptureRequest.JPEG_GPS_LOCATION, location);
                b.set(CaptureRequest.JPEG_QUALITY, jpegQuality);
                // The activity can be portrait-locked. Freeze physical pose at shutter time,
                // and let the camera encode either rotated pixels or the matching EXIF tag.
                int jpegDegrees=VideoOrientation.recorderHint(photoPose,sensorOrientation,
                        lensFacing==CameraCharacteristics.LENS_FACING_FRONT,requiredQuarterTurns()*90);
                b.set(CaptureRequest.JPEG_ORIENTATION, jpegDegrees);
                b.addTarget(stillReader.getSurface());
                b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                b.set(CaptureRequest.CONTROL_AF_MODE,
                        continuousAf());
                applyControlsTo(b, true);
                applyFocusSettings(b);
                CaptureRequest still = b.build();
                long stall = 0;
                try {
                    android.hardware.camera2.params.StreamConfigurationMap map =
                            characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                    if (map != null && jpegSize != null)
                        stall = map.getOutputStallDuration(android.graphics.ImageFormat.JPEG, jpegSize);
                } catch (IllegalArgumentException unsupported) { Log.w(TAG, "JPEG stall unavailable"); }
                long deadline = CapturePolicy.deadline(still.get(CaptureRequest.SENSOR_EXPOSURE_TIME),
                        still.get(CaptureRequest.SENSOR_FRAME_DURATION), stall);
                SessionStats.put("photo.deadlineMs", deadline);
                captureStillRequest(still, requestId, onDone);
                handler.postDelayed(() -> failStill(requestId, onDone, true), deadline);
                Log.i(TAG, "still capture requested, recording=" + recording);
            } catch (Throwable t) {
                Log.e(TAG, "captureStill failed", t);
                failStill(requestId, onDone);
            }
        });
    }

    /**
     * Switch to a different camera id, for the on-screen switch button.
     *
     * <p>Thin public wrapper over {@link #switchCamera(String)} so callers outside
     * the engine do not need to know the reopening rules (refused while
     * recording, session closed before the new device is opened).
     *
     * @param id target camera id
     */
    public void switchCameraTo(String id) {
        if (id == null || id.equals(cameraId)) {
            return;
        }
        switchCamera(id);
    }

    public void setAudioPreview(boolean active) {
        handler.post(() -> {
            if (active && !wantsAudioPreview) previewRetried = false;
            wantsAudioPreview = active;
            if (!active) stopAudioPreview();
            else syncAudioPreview();
        });
    }

    private void syncAudioPreview() {
        handler.removeCallbacks(syncAudioPreview);
        if (!wantsAudioPreview || cameraClosed || device == null || state != State.IDLE
                || recordingAudio != null || recorder != null) return;
        if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        if (previewAudio != null && !previewAudio.closed()) return;
        RecordingAudio capture = new RecordingAudio(app, cameraSettings, null);
        capture.showEffectLevels(showEffectLevels);
        if (!capture.needsPreviewInput()) return;
        if (capture.start()) previewAudio = capture;
        else handler.postDelayed(syncAudioPreview, 200);
    }

    private void stopAudioPreview() {
        handler.removeCallbacks(syncAudioPreview);
        if (previewAudio == null) return;
        closingPreviewAudio = previewAudio;
        previewAudio = null;
        closingPreviewAudio.stop(android.os.SystemClock.elapsedRealtimeNanos(), true);
    }

    private boolean previewRetried;
    void retryPreview(RecordingAudio expected) {
        handler.post(() -> {
            if (previewRetried || previewAudio != expected || expected.directActive() || !wantsAudioPreview || cameraClosed || recording
                    || recorder != null || recordingAudio != null || state != State.IDLE
                    || !RecordingAudio.usbEnabled(cameraSettings)) return;
            previewRetried = true;
            stopAudioPreview();
            syncAudioPreview();
        });
    }

    public void refreshPreviewInput() {
        handler.post(() -> {
            previewRetried = false;
            stopAudioPreview();
            syncAudioPreview();
        });
    }

    public void refreshAudioEffects() {
        handler.post(() -> {
            com.miuicam.recorder.settings.AudioFxSettings preferences =
                    new com.miuicam.recorder.settings.AudioFxSettings(cameraSettings);
            if (recordingAudio != null) recordingAudio.configure(preferences);
            if (previewAudio != null) previewAudio.configure(preferences);
            else syncAudioPreview();
        });
    }

    public void showAudioEffectLevels(boolean show) {
        handler.post(() -> {
            showEffectLevels = show;
            if (recordingAudio != null) recordingAudio.showEffectLevels(show);
            if (previewAudio != null) {
                previewAudio.showEffectLevels(show);
                if (!previewAudio.needsPreviewInput()) stopAudioPreview();
            } else if (show) {
                syncAudioPreview();
            }
        });
    }

    public AudioEffectTelemetry audioEffectTelemetry() {
        RecordingAudio audio = recordingAudio != null ? recordingAudio : previewAudio;
        return audio == null ? null : audio.effectTelemetry();
    }

    public AudioInputMeter.Reading audioEffectLevels() {
        RecordingAudio audio = recordingAudio != null ? recordingAudio : previewAudio;
        return audio == null ? null : audio.outputLevels();
    }

    public String audioMonitorStatus() {
        RecordingAudio audio = recordingAudio != null ? recordingAudio : previewAudio;
        return audio == null ? "" : audio.monitorStatus();
    }

    private VideoStamp recordingStamp(int rotation){
        String spec=updateVideoStats();
        return spec==null?null:VideoStamp.active(app,cameraSettings,rotation,spec,this::meterInput);
    }

    public String updateVideoStats(){
        if(videoSize==null||!videoMode)return null;
        String spec=Optics.size(videoSize)+" · "+videoFps()+"P · "+(useHevc()?"HEVC":"H.264");
        SessionStats.put("video.config",spec);
        if(cameraId!=null)SessionStats.put("video.candidates."+cameraId,formats.toString());
        return spec;
    }

    public MeterInput meterInput() {
        RecordingAudio audio = recordingAudio != null ? recordingAudio : previewAudio;
        return audio == null ? null : audio.meterInput;
    }

    public int audioInputPeaks() {
        RecordingAudio audio = recordingAudio != null ? recordingAudio : previewAudio;
        return pausedState || audio == null ? 0 : audio.meter.fastPeaks();
    }

    public AudioInputMeter.Reading audioInputLevels() {
        RecordingAudio audio = recordingAudio != null ? recordingAudio : previewAudio;
        return audio == null ? null : audio.meter.snapshot();
    }

    /** @return whether the current take is paused. */
    public boolean isPaused() {
        return pausedState;
    }

    /**
     * USB 闂傚倷绀佺紞濠囧绩闁秴绠扮紓浣股戝▍鐘绘煏閸繍妲搁柣顓燁殕娣囧﹪顢涘顓熷創濡炪倖娉﹂崶銊у弳濠电偞鍨堕…鍥ㄦ櫠濞戙垺鍊?闂傚倷绀佸﹢杈╁垝椤栨粍鏆滈柨娑樺閸嬫挾鎲撮崟顐熸灆閻庤娲橀〃鍫ュ焵椤掑﹦绉甸柛锝庡枛铻為柟杈鹃檮閻撱儲绻涢幋鐑囦緵婵＄嫏鍛＜?b>缂傚倸鍊搁崐鐑芥倿閿曞倸绠伴悹鍥ф▕閻掕姤銇勯幇鈺佸姌濞存粌缍婇弻鐔煎箚瑜嶉弳杈ㄣ亜閵堝懏鍣虹紒缁樼洴瀹曞ジ濡烽敂浠嬫暘闂備浇澹堝畷鐢稿窗閹捐泛鍨濋柍鍝勫暊閸嬫捇鏁愭惔婵堢泿闂佺粯鎸荤换鍕焵椤掍緡鍟忛柛鐘冲浮瀹曟垿骞樼紒妯煎幐闂佺鏈划宀勩€傞崗绗轰簻?/b>闂傚倷鐒︾€笛呯矙閹寸偟闄勯柡鍐ㄥ€荤粻鏂款熆鐠轰警鍎戦柍缁樻⒐閵囧嫰骞樼捄鐑樼€鹃梺缁樺笂缁瑩寮婚埄鍐╁闁惧繐婀遍惁鍫ユ⒒娴ｇ绾х紒顔肩箻婵＄敻骞囬弶鍨祮闂佺粯鍔樼亸娆撳储椤掑嫭鈷?     *
     * <p>闂傚倸顭崑鍕洪妶澶婄疇婵せ鍋撳┑锛勵棎缁犳稑鈽夊Ο纰辨Т闂備焦鎮堕崕娲偂閸儱鑸瑰ù鐘差儐閻撶喖鏌曟繛鍨姎妞ゅ浚鍋婇弻鐔碱敊绾柉鍚梺璇″枙缁瑩鐛径灞稿亾閿濆骸澧伴柣娑栧劜缁绘盯骞嬮悙鏉戠殤闂佺顑嗛幐鑽ゆ崲?MP4 闂傚倷绀侀幉锟犳偡椤栨稓顩叉繝闈涙４閼板灝霉閿濆懏璐￠柍缁樻閺屽秷顧侀柛鎾跺枎椤曪綁宕奸弴鐔告闂佺粯锕㈠褍顕ラ幘缁樼厸濠㈣泛鑻崜閬嶆煟閹炬剚妲烘俊鍙夊姇閳规垹鈧綆鍋勫▓宀勬倵閸忓浜鹃梺鍛婃处閸樼厧顕ラ幘鏂ユ斀闁绘ɑ鐟ョ€氼剚鎱ㄩ崼銉︾厓鐟滄粓宕曢幖浣稿耿婵°倕鍟板畷娲⒒娴ｅ憡鍟為柣鐕傚濠€浣虹磽?     * 闂傚倷鐒︾€笛呯矙閹达附鍋嬮煫鍥ㄦ媼濞差亜閿ゆ俊銈勮兌閸?闂?缂傚倸鍊风欢锟犲垂闂堟稓鏆﹂柣銏ゆ涧閸ㄦ繈鏌ｉ幋鐐冩粓宕戦敐澶嬬叆闁哄洦顨呮禍楣冩⒑閸涘鐒藉┑顔炬暬钘?/ 闂傚倷绀侀幉锟犳偡閵壯呯煋鐎规洖娲ㄦ稉宥夋煥濠靛棭妲归柡鍜佸墮椤法鎹勯搹鐟邦暤闂佺顑嗛幑鍥х暦閹烘埈娼╂い鎺戝€甸崑鎾诲礂閼测晝顔曢梺鍓插亝缁诲嫭绂掑☉娆庣箚闁圭粯甯楅崯鐐电磼鐎ｎ亶妲告い鎾冲悑瀵板嫭绻濋崘鍙ユ埛缂傚倸鍊搁崐鎼佸磹瑜版帗鍋嬫繝濠傜墛閸嬪绻濇繝鍌滃缂佲偓閸懇鍋撻獮鍨姎婵☆偅顨堝濠囨偡閹佃櫕顫嶉梺鍦亾閸撴岸宕曟惔锝囩＜缂備焦顭囬。鏌ユ煙瀹勭増鍤€缂佺姵绋戦～婵囨綇閳哄﹤鏅紓鍌氬€搁崐椋庢閿熺姴鍌ㄥù鐘差儏閻掑灚銇勯幋顓炲闁瑰啿绻橀幃楣冩焼瀹ュ棛鍘遍梺缁樺灥濡鎮橀悢铏圭＜闁哄啠鍋撻柟绋垮暱閻ｇ兘骞嬪┑鎰兊濡炪倖鎸炬慨浼村焵椤掆偓閿曨亪寮?     */
    public boolean canRequestUsbPermission() {
        return state == State.IDLE && recordingAudio == null && !finishThreadAlive;
    }

    private String selectedAttachment;

    public void onUsbTopologyChanged(android.hardware.usb.UsbDevice usbDevice, boolean detached) {
        handler.post(() -> {
            SessionStats.event(detached?"USB 设备断开":"USB 设备接入",null);
            if (detached && recordingAudio != null) recordingAudio.detached(usbDevice);
            if (detached && previewAudio != null) previewAudio.detached(usbDevice);
            if (detached) { selectedAttachment = null; return; }
            if (usbDevice == null || !wantsAudioPreview || !canStartRecording() || recordingAudio != null
                    || cameraClosed || !RecordingAudio.usbEnabled(cameraSettings)) return;
            try {
                android.hardware.usb.UsbManager host = app.getSystemService(android.hardware.usb.UsbManager.class);
                if (host == null || !host.hasPermission(usbDevice)
                        || !com.nbrecorder.audio.UsbSession.candidate(usbDevice)) return;
                String cid = AudioJournal.instance.connection(usbDevice);
                if (cid.equals(selectedAttachment)) return;
                selectedAttachment = cid;
                previewRetried = false;
                if (previewAudio != null && previewAudio.directActive()) return;
                stopAudioPreview();
                syncAudioPreview();
            } catch (RuntimeException ex) { SessionStats.event("USB 热插查询失败",ex); }
        });
    }

    private void stopSegmentInternal(String reason) {
        if (!recording) {
            return;
        }
        recording = false;
        setState(State.STOPPING);
        long durationMs = elapsedMediaMs();
        // Stop submitting video at shutter release while the microphone and muxer drain.
        if (videoFilter != null) videoFilter.finishEncoderInput();
        long stopBoottime = android.os.SystemClock.elapsedRealtimeNanos();
        RecordingAudio audio = recordingAudio;
        recordingAudio = null;
        if (audio != null) audio.stop(stopBoottime, false);
        long videoAnchor = audio == null ? 0 : audio.clock.origin;
        if (videoFilter != null && videoFilter.firstEncoderFrameNanos() > 0) {
            videoAnchor = videoFilter.firstEncoderFrameNanos() + (stopBoottime - System.nanoTime());
        }
        final long targetAnchor = videoAnchor;

        boolean videoOk = false;
        long videoBytes = 0;
        try {
            recorder.stop();
            videoOk = true;
            videoBytes = segmentVideo != null ? segmentVideo.length() : 0;
        } catch (Throwable t) {
            Log.w(TAG, "recorder.stop failed: " + t);
        }
        cleanupRecorder();

        try {
            if (session != null) {
                session.close();
                session = null;
            }
            startPreviewSession(null);
        } catch (Throwable t) {
            Log.w(TAG, "restore preview failed: " + t);
        }

        final File video = segmentVideo;
        final boolean vOk = videoOk && videoBytes > 1024;
        final long dur = durationMs;
        final int idx = segmentIndex;
        final long startedAt = segmentStartMs;
        final String why = reason;
        final VideoFormat expected=selectedFormat;
        final CameraCatalog source=catalog;
        final String runKey=expected==null?route():formatKey(expected)+":"+(segmentGl?"gl":"direct")+
                ":stamp="+segmentStamp+":tone="+(tone!=null&&tone.active())+":filter="+proFilter;

        setState(State.REMUXING);
        finishThreadAlive = true;
        new Thread(() -> {
            try {
                finishSegment(idx, startedAt, dur, vOk, video, audio, targetAnchor, why,expected,runKey,source);
            } finally {
                finishThreadAlive = false;
                handler.post(() -> {
                    if (state == State.REMUXING || state == State.IDLE) setState(State.IDLE);
                });
            }
        }, "MCAM_Finish").start();
    }

    /** 闂傚倷绀侀幉锟犳嚌妤ｅ啯鍋嬮柟閭﹀墻閸?+ 闂傚倷绀侀幉锟犳偡閿曞倸鍨傞柣銏㈡暩閸楁岸鏌ｉ幋锝嗩棄鏉╂繈姊虹粙鎸庢拱缂侇喖鐭傚畷鐢告焼瀹ュ棛鍘搁梺绋挎湰绾板秹鎯屽Δ浣虹?IO闂?0MB 缂傚倸鍊峰ù鍥ㄧ椤掍焦鍙忛梻鍫熶緱閻掕姤淇婇妶鍛櫤闁稿骸鐭傞弻锝夊箛闂堟稑鈷掗梺鎼炲€栭崹鍦閹烘挸绶為悗锝庝簽椤戝倹淇婇妶鍥㈡繛宸幗娣?*/
    private void finishSegment(int idx, long startedAt, long durMs, boolean videoOk,
                               File video, RecordingAudio audio, long videoAnchor, String reason, VideoFormat expected,String key,CameraCatalog source) {
        long videoUs = 0;
        boolean remuxOk = false;
        File finalFile = null;
        String note = reason == null ? "" : reason;
        String windows="NOT_RUN", match="NOT_RUN", muxState="NOT_RUN", album="NOT_RUN";
        long fitFrames=-1;
        boolean audioClosed = audio == null || audio.await();
        AudioSource src = audioClosed && audio != null ? audio.source() : AudioSource.NONE;
        long audioUs = audioClosed && audio != null ? audio.frames() * 1_000_000 / audio.format.rate : 0;
        long audioOffsetUs = videoAnchor > 0 && audio != null && audio.clock.origin > 0
                ? (audio.clock.origin - videoAnchor) / 1000 : 0;
        File wav = audioClosed && audio != null && audio.usableWav() ? audio.file : null;
        if (!audioClosed) note += " audio_close_timeout";
        else if (audio != null && audio.failure() != null) note += " audio_error";
        Log.i(TAG, "finish audio=" + src + " offsetUs=" + audioOffsetUs + " durationUs=" + audioUs);

        if (videoOk && wav != null && wav.length() > 44) {
            finalFile = new File(workDir, "mux_" + idx + "_" + startedAt + ".mp4");
            long t0 = System.currentTimeMillis();
            int rc;
            File processed = null, aligned = null;
            try {
                long[] originalTracks = Mp4TrackDurations.read(video);
                long duration = originalTracks == null ? 0 : originalTracks[0];
                if (duration > 0) {
                    aligned = TakeSafety.aligned(wav, duration, audioOffsetUs);
                    wav = aligned;
                }
                try (java.io.RandomAccessFile fit = new java.io.RandomAccessFile(wav,"r")) {
                    fitFrames = audio.format.dataBytes(fit) / audio.format.frameBytes;
                }
                File muxAudio = wav;
                if (audio.renderEffects()) {
                    processed = File.createTempFile("fx_" + idx + "_" + startedAt + "_",".wav",workDir);
                    long fxStart = android.os.SystemClock.elapsedRealtime();
                    try {
                        if (workDir.getUsableSpace() - SPACE_RESERVE < wav.length()
                                + 2L * (video.length() + wav.length()))
                            throw new java.io.IOException("No space for the processed audio and MP4");
                        VideoAudioFx.render(wav, processed, audio.spans, audio.fx.config,
                                audio.fx.inputGain, audio.fx.autoGain, audio.changes);
                        muxAudio = processed;
                        Log.i(TAG, "AUDIO-FX rendered " + audio.spans.size() + " spans, "
                                + audio.changes.size() + " settings changes, " + wav.length() + " B in "
                                + (android.os.SystemClock.elapsedRealtime() - fxStart) + " ms");
                    } catch (java.io.IOException | RuntimeException ex) {
                        Log.w(TAG, "AUDIO-FX fallback to original audio", ex);
                        note += " fx_error";
                        fail("音频处理失败，正在保存原声录像", null);
                        processed.delete();
                    }
                }
                PcmFormat pcm = audio.format;
                AudioChecks.wavStats(wav,muxAudio,pcm,audio.takeId);
                SessionStats.put("audio.dsp",AudioChecks.obj("render",muxAudio!=wav,"inputChannels",pcm.channels,"outputChannels",pcm.channels,"rate",pcm.rate,"bits",pcm.bits));
                Log.i(TAG, "MUX-PCM " + pcm.rate + " Hz " + pcm.channels + " ch " + pcm.bits
                        + " bit " + (pcm.bytesPerSecond * 8) + " bps fx=" + (muxAudio != wav));
                if (pcm.bits == 16 && pcm.rate <= 65535) {
                    rc = io.uac.core.UacMp4Remux.nativeRemuxEx(video.getAbsolutePath(),
                            muxAudio.getAbsolutePath(), finalFile.getAbsolutePath(), audioOffsetUs);
                } else {
                    PcmMp4.mux(video, muxAudio, finalFile, audioOffsetUs);
                    rc = 0;
                }
                if(rc==0)windows=Mp4TrackDurations.verifySamples(finalFile,muxAudio,pcm,audioOffsetUs,audio.takeId);
            } catch (Throwable t) {
                Log.e(TAG, "PCM mux failed", t);
                rc = -3;
            } finally {
                if (aligned != null) aligned.delete();
                if ("PASS".equals(windows) && processed != null && processed.exists() && !processed.delete())
                    Log.w(TAG, "Could not remove audio processing temporary file");
            }
            long ms = System.currentTimeMillis() - t0;
            if (rc == 0 && finalFile.exists() && finalFile.length() > 1024) {
                remuxOk = true;
                muxState = "PASS";
                Log.i(TAG, String.format(java.util.Locale.US,
                        "MUX-OK seg#%d out=%s (%d B) video=%d B wav=%d B offsetUs=%d in %d ms",
                        idx, finalFile.getName(), finalFile.length(),
                        video.length(), wav.length(), -audioOffsetUs, ms));
            } else {
                Log.e(TAG, "MUX-FAIL seg#" + idx + " rc=" + rc + " in " + ms + " ms");
                muxState = "FAIL";
                note += " remux_rc=" + rc;
                finalFile = null;
                fail("音视频封装失败，已保留录像临时文件", null);
            }
        } else if (videoOk) {
            finalFile = video;
            note += " video_only";
            fail("此片段没有可用音频，已保留视频画面", null);
        }

        if (finalFile != null && finalFile.exists() && finalFile.length() > 1024) {
            writeExif(finalFile, startedAt);
        }

        // Measure the two track durations BEFORE publishing.
        //
        // publish() copies the file into MediaStore and the intermediates are
        // deleted right after, so reading afterwards found nothing and reported
        // videoTrackUs=0/audioTrackUs=0. Reading the local file here is also
        // simpler than going through a content:// uri.
        long[] tracks = null;
        if (finalFile != null && finalFile.exists() && finalFile.length() > 1024) {
            tracks = Mp4TrackDurations.read(finalFile);
            AudioChecks.inspectTracks(finalFile);
            if(remuxOk)match=Mp4TrackDurations.inspectPcm(finalFile,tracks,audio.format);
            if(audio!=null)try{
                org.json.JSONObject latest=SessionStats.snapshot();
                AudioJournal.instance.output(audio.takeId,"file",AudioChecks.obj("extractor",latest.opt("output.extractor"),
                        "sampleEntry",remuxOk?latest.opt("output.pcmEntry"):null));
            }catch(org.json.JSONException ignored){}
            SessionStats.put("output.video",null);
            SessionStats.put("output.audio",null);
            if(tracks!=null){
                readTrackDurationsUs(finalFile,expected,key,source);
                if(remuxOk&&tracks[0]>0&&tracks[1]>0&&audio!=null&&audio.format!=null){
                    SessionStats.put("verified."+key,"双轨时长均为正 · 帧率为配置，内容另验");
                    PcmFormat format=audio.format;
                    SessionStats.put("output.muxInput","PCM "+format.rate+" Hz "+format.channels+" ch "+format.bits+" bit "+tracks[1]+" us");
                }
            }
        }

        MediaStoreSink.Published pub = null;
        if (remuxOk && (tracks == null || tracks[0] <= 0 || tracks[1] <= 0)) {
            fail("成片轨道校验失败，已保留录像临时文件", null);
            finalFile = null;
            remuxOk = false;
        }
        boolean audioVerified="PASS".equals(windows)&&"PASS".equals(match);
        if (remuxOk && !audioVerified) {
            note += " audio_unverified";
            fail("音轨抽检或格式未通过确认，已保留原始素材",null);
        }
        if (audioClosed && wav != null && audio.failure() != null) {
            fail("录制中音频中断，成片可能包含静音区间", null);
        }
        if (finalFile != null && finalFile.exists() && finalFile.length() > 1024) {
            String name = MediaStoreSink.fileName(startedAt);
            MediaStoreSink.Result result = sink.submit(finalFile, name);
            pub = result.saved;
            album = pub!=null?"PASS":result.state==MediaStoreSink.State.UNKNOWN?"UNKNOWN":"FAIL";
            note += " publication=" + result.state;
            if (pub != null) {
                videoUs = probeDurationUs(finalFile);
            } else {
                fail(result.state == MediaStoreSink.State.UNKNOWN
                        ? "录像提交结果不明，已保留临时文件" : "录像发布失败，已保留临时文件", null);
            }
        }

        if(audio!=null){
            boolean known=audioClosed&&fitFrames>=0;
            String trackState=tracks==null?("NOT_RUN".equals(muxState)?"NOT_RUN":"UNKNOWN"):
                    tracks[0]>0&&tracks[1]>0?"PASS":"FAIL";
            org.json.JSONObject output=AudioChecks.obj("takeId",audio.takeId,
                    "elapsedNs",android.os.SystemClock.elapsedRealtimeNanos(),"audioClosed",audioClosed,
                    "capturedTimelineFrames",audioClosed?audio.frames():null,
                    "fitFrames",known?fitFrames:null,"offsetUs",audioOffsetUs,
                    "tailTrimFrames",known?Math.max(0,audio.frames()-fitFrames):null,
                    "tailSilenceFrames",known?Math.max(0,fitFrames-audio.frames()):null,
                    "mux",muxState,"dualTracks",trackState,"videoUs",tracks==null?null:tracks[0],
                    "audioUs",tracks==null?null:tracks[1],"formatMatches",match,"pcmWindows",windows,
                    "album",album,"fullContentSync","NOT_RUN");
            AudioJournal.instance.output(audio.takeId,"result",output);
            SessionStats.put("output.result",output);
        }
        if (pub != null) {
            if (!remuxOk || audioVerified) MediaStoreSink.discardConfirmedSource(finalFile);
            if (audio != null && TakeSafety.disposable(audioClosed, audio.failure() == null && !note.contains("fx_error"),
                    remuxOk && audioVerified, true)) {
                video.delete();
                audio.file.delete();
            }
        } else {
            Log.w(TAG, "Unpublished recording preserved in " + workDir);
        }

        SegmentResult sr = new SegmentResult(idx, startedAt, durMs, videoOk, src, remuxOk,
                pub, videoUs, audioUs, audioOffsetUs, note);
        // Track durations were measured from finalFile BEFORE publish,
        // because publish copies the file into MediaStore and the
        // intermediates are deleted immediately afterwards.
        if (tracks != null) {
            sr.videoTrackUs = tracks[0];
            sr.audioTrackUs = tracks[1];
        }
        Log.i(TAG, "AV CHECK: videoTrack=" + sr.videoTrackUs + "us audioTrack="
                + sr.audioTrackUs + "us deltaMs=" + sr.avDeltaMs()
                + " (container track durations; compare against ffprobe)");
        Listener currentListener = listener;
        if (currentListener != null) {
            currentListener.onSegmentFinished(sr);
        }
    }

    /**
     * 闂?MP4 闂?EXIF闂傚倷鐒︾€笛呯矙閹存繐鑰? 闂傚倷绀侀幉锛勬暜閸ヮ剙纾归柡宓懏娈兼繛鎾村焹閸嬫挾鈧娲橀〃濠囥€佸鈧敐鐐侯敄閽樺澹曢悗骞垮劚椤︿即寮查鈧…璺ㄦ崉閾忕懓顣甸梺?     *
     * <p>闂傚倷鑳堕…鍫澝瑰璺虹煑闁告劦鍠栬繚閻庡箍鍎遍ˇ顖滅棯瑜旈弻鏇熷緞濞戞﹩娲梺缁樼墵娴滃爼寮?     * <pre>
     *   Make               Build.MANUFACTURER   闂?婵犵數濮靛ú鏍濮掓悊
     *   Model              Build.MODEL          闂?婵犵數濮靛ú鏍濮掝泭
     *   闂傚倷鑳堕…鍫㈡崲閹板叓鍥敍濮樻崘鈧潡鏌?              LENS_INFO_AVAILABLE_APERTURES[0] 闂?婵犵數濮靛ú鏍ь嚗婵″ aperture=
     *   ISO                SENSOR_SENSITIVITY   闂?婵犵數濮靛ú鏍ь嚗婵″ iso=
     *   闂傚倷绀侀幖顐⒚洪敂鐐床闁稿瞼鍋涢崒銊︾節婵犲倻澧曠紒顐㈢Ч閺屾盯顢曢敐鍡欘槰闂?          SENSOR_EXPOSURE_TIME 闂?婵犵數濮靛ú鏍ь嚗婵″ exposure=
     *   DateTimeOriginal   segmentStartWallMs   闂?婵犵數濮靛ú鏍箑閳х悾y (ISO 8601)
     * </pre>
     * 婵犵數鍋為崹鍫曞箰閸濄儳鐭撻梻鍫熷厷閿濆绠瑰ù锝囶焾閻濇﹢姊洪崨濠勭畵閻庢凹鍣ｉ崺鈧い鎺戝€搁崢瀵糕偓瑙勬礃瀹€鍛婁繆閸洖骞㈡俊顖滃帶婵椽姊绘担鐟邦嚋缂佸甯￠、鏍偓纰樺亾ild 闂傚倷鑳堕…鍫ユ晝閿曞倸鍌ㄧ憸鎴﹀Φ閹邦垼妲鹃梺?*闂傚倷绀侀幉锟犲礉閺嶎厽鍋￠柕濞у嫬搴婂┑顔姐仜閸嬫挾鈧娲橀〃濠傜暦濮椻偓閸╋繝宕掑☉鍗炴櫃闂?*闂傚倷鐒︾€笛呯矙閹寸偟闄勯柡鍐ㄥ€荤粻鏂款熆閼搁潧濮囬柣顓燁殜閺屾稓浠﹂崜褎鍣梺鑽ゅ枂閸ㄥ綊婀侀梺缁樏肩拃锕傚船閾忓湱纾界€广儱鎳愯倴闂佽鍠楁竟鍡樼閿曞倹鍤岄柟娈垮櫘濡插綊姊绘担鍛婂暈閻㈩垱甯掕灋婵炲棙鎸搁弸浣广亜閺囨浜炬繝?     */
    private void writeExif(File mp4, long startedAtWallMs) {
        try {
            com.miuicam.recorder.watermark.Mp4ExifWriter.Fields f =
                    new com.miuicam.recorder.watermark.Mp4ExifWriter.Fields();
            f.make = exifCollector.make();
            f.model = exifCollector.model();
            f.aperture = exifCollector.aperture();
            f.iso = exifCollector.iso();
            f.focalLengthMm = exifCollector.focalLength();
            float sec = exifCollector.exposureSec();
            f.exposure = sec > 0 ? (sec >= 0.3f
                    ? String.format(java.util.Locale.US, "%.1fs", sec)
                    : "1/" + Math.round(1.0 / sec) + "s") : "";
            java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ssZ", java.util.Locale.US);
            f.dateTimeOriginal = iso.format(new java.util.Date(startedAtWallMs));
            boolean ok = com.miuicam.recorder.watermark.Mp4ExifWriter.write(mp4, f);
            Log.i(TAG, "EXIF " + (ok ? "OK" : "SKIP") + "  " + f);
        } catch (Throwable t) {
            Log.w(TAG, "writeExif failed: " + t);
        }
    }

    private void abortAudioTrack() {
        RecordingAudio audio = recordingAudio;
        recordingAudio = null;
        if (audio != null) audio.stop(android.os.SystemClock.elapsedRealtimeNanos(), true);
    }

    // ==================================================================
    // 闂佽姘﹂～澶愬箖閸洖纾块梺顒€绉撮惌?    // ==================================================================

    private long probeDurationUs(File f) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            String d = r.extractMetadata(
                    android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d != null ? Long.parseLong(d) * 1000L : 0L;
        } catch (Throwable t) {
            return 0L;
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private static int pickFps(CameraCharacteristics ch, int target) {
        List<Range<Integer>> rs = Caps.fpsRanges(ch);
        for (Range<Integer> r : rs) {
            if (r.getLower() != null && r.getUpper() != null
                    && r.getLower() == target && r.getUpper() == target) {
                return target;
            }
        }
        int best = 0;
        for (Range<Integer> r : rs) {
            int up = r.getUpper() != null ? r.getUpper() : 0;
            int lo = r.getLower() != null ? r.getLower() : 0;
            if (up >= target && lo <= target && up > best) {
                best = up;
            }
        }
        if (best >= target) {
            return target;
        }
        int max = 0;
        for (Range<Integer> r : rs) {
            int up = r.getUpper() != null ? r.getUpper() : 0;
            if (up > max) {
                max = up;
            }
        }
        return max > 0 ? max : 30;
    }

    /**
     * Choose the preview stream size for a given recording size.
     *
     * <p>Public + static so the UI can resolve it BEFORE the GL pipeline hands
     * its Surface to the camera: SurfaceTexture's producer buffer has to be the
     * right size at that moment, and a 1x1 default is what made the preview blurry.
     */
    public static Size pickPreviewSizeFor(CameraCharacteristics ch, Size video) {
        return pickPreviewSize(ch, video);
    }

    private static Size pickPreviewSize(CameraCharacteristics ch, Size video) {
        android.hardware.camera2.params.StreamConfigurationMap map =
                ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) {
            return video;
        }
        Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
        if (sizes == null || sizes.length == 0) {
            return video;
        }
        double ar = (double) video.getWidth() / video.getHeight();
        Size best = null;
        for (Size s : sizes) {
            double a = (double) s.getWidth() / s.getHeight();
            if (Math.abs(a - ar) > 0.02 || s.getWidth() > video.getWidth()) {
                continue;
            }
            if (best == null || s.getWidth() > best.getWidth()) {
                best = s;
            }
        }
        return best != null ? best : video;
    }

    private boolean useHevc() {
        return "HEVC".equals(cameraSettings.get("video.codec", "H.264"));
    }

    private void cleanupRecorder() {
        recordingDevicePose = null;
        if (videoFilter != null) {
            videoFilter.stop();
            videoFilter = null;
        }
        recorderSurface = null;
        if (encoderSurface != null) {
            encoderSurface.release();
            encoderSurface = null;
        }
        if (recorder != null) {
            try {
                recorder.reset();
            } catch (Throwable ignored) {
            }
            try {
                recorder.release();
            } catch (Throwable ignored) {
            }
            recorder = null;
        }
        // The reader is a session output, so it must go with the session.
        closeStillReader();
    }

    private void setState(State s) {
        state = s;
        SessionStats.put("camera.state",s.name());
        if (s == State.IDLE) handler.post(syncAudioPreview);
        Listener l = listener;
        if (l != null) {
            l.onStateChanged(s);
        }
    }

    private void fail(String msg, Throwable t) {
        SessionStats.event("相机或录制失败 · "+state,t);
        Log.e(TAG, msg, t);
        Listener l = listener;
        if (l != null) {
            l.onError(msg, t);
        }
    }

    public String[] pendingArtifacts() {
        File[] fs = workDir.listFiles();
        if (fs == null) {
            return new String[0];
        }
        String[] out = new String[fs.length];
        for (int i = 0; i < fs.length; i++) {
            out[i] = fs[i].getName() + "(" + fs[i].length() + ")";
        }
        Arrays.sort(out);
        return out;
    }
}



