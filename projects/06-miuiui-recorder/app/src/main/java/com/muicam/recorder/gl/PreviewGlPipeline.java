package com.miuicam.recorder.gl;

import com.miuicam.recorder.engine.LutEffect;


import com.miuicam.recorder.watermark.VideoStamp;
import com.miuicam.recorder.engine.SessionStats;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

/**
 * 婵犵數濮烽。钘壩ｉ崨鏉戠；闁告侗鍙庨悢鍡樹繆椤栨氨姣為柛瀣尭椤繈鎮℃惔锝勬闂?LUT 缂傚倸鍊搁崐鎼佸磹閻戣姤鍤勯柤鎼佹涧閸ㄦ棃鎮楅棃娑欏暈妞ゎ偅娲熼弻锟犲炊閵夈儳浠奸梺鍛婅壘缂嶅﹪鐛弽顬ュ酣顢楅埀顒佷繆娴犲鐓涢柛婊€绀佹晶顖炴煙娓氬灝濡兼い顐ｇ矒瀹曞崬螖閳ь剛绮昏ぐ鎺撶厵妞ゆ牗绮岄弸娑欐叏婵犲啯銇濋柟顔界矒閸╋繝宕掑☉姘到闂傚倷娴囬～澶岀矈閹绢喖鐒垫い鎺嶇劍閻忛亶鏌￠埀顒勬晝閸屾稓鍘?SurfaceTexture 闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊绀侀崵顒勬煕閹捐泛鏋涢柣娑卞枟閹棃鍩ラ崱妯哄厞婵＄偑鍊栭幐楣冨窗瀹ュ拋娼╅柨鏇炲€归埛鎴︽煙閼测晛浠滈柛鏃堟涧閳规垿鍨鹃搹顐㈡灎濡炪們鍨哄Λ鍐蓟閸℃鍚嬮柛鈥崇箲鐎?GLSL 3D LUT闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁搞倖鍔栭妵鍕冀椤愵澀绮堕梺姹囧€ら崳锝夊蓟瀹ュ牜妾ㄩ梺鍛婃尵閸犲酣顢氶敐澶婇唶闁哄洨鍋ら崬鍫曟⒑缂佹ɑ鈷掓い顓炵墢閸犲﹤顓兼径瀣ф嫼闂佺鍋愰崑娑㈠焵椤戞儳鈧繂鐣烽敐澶婄闁靛ě鍕啎?TextureView闂?
 *
 * <pre>
 *   Camera2 闂傚倸鍊搁崐椋庣矆娓氣偓瀹曨垶宕稿Δ鈧崒銊︾節婵犲倻澧曠痪鎯ь煼閺岀喖宕滆鐢盯鏌ｉ幘鍐叉殻闁哄本绋栫粻娑㈠箼閸愨敩锔界箾鐎涙鐭掔紒鐘崇墪椤?SurfaceTexture(OES) 闂傚倸鍊搁崐椋庣矆娓氣偓瀹曨垶宕稿Δ鈧崒銊︾節婵犲倻澧曠痪鎯ь煼閺岀喖宕滆鐢盯鏌ｉ幘鍐叉殻闁哄本绋栫粻娑㈠箼閸愨敩锔界箾鐎涙鐭掔紒鐘崇墪椤?[LutRenderer] 闂傚倸鍊搁崐椋庣矆娓氣偓瀹曨垶宕稿Δ鈧崒銊︾節婵犲倻澧曠痪鎯ь煼閺岀喖宕滆鐢盯鏌ｉ幘鍐叉殻闁哄本绋栫粻娑㈠箼閸愨敩锔界箾鐎涙鐭掔紒鐘崇墪椤?Surface(TextureView)
 * </pre>
 *
 * <p>婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犳彃霉閿濆懎顥忔繛瀛樼墵閺屾洘绻涜閸燁偊鎮樻繝鍥ㄢ拺闁告挻褰冩禍鐐烘煕閻樿櫕宕岄柛鈹垮灲瀵挳濮€閿涘嫬骞堟俊鐐€栭崝妤佹叏閹绢喖绀夋繝濠傚幘瑜版帗鍋愮紒娑氼攰閳ь剙娼￠弻?OES 缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇炲€哥壕鍧楁煕閹邦垼鍤嬮柤鏉挎健濮婃椽顢楅埀顒傜矓鐎靛摜涓嶉柡宓偓閺€浠嬫煟濡搫绾у璺哄閺岋繝宕担绋款潽缂備胶绮惄顖氱暦閸楃偐鏋庨柟瀛樼妇閸欘湷era2 闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊绀侀崵顒勬煕閵娿儱鏆遍柍璇查叄婵偓闁靛牆瀛╅弲锝夋⒑闂堟稓绠冲┑顔惧厴钘濋柍鍝勬噺閳锋垹绱撴担濮戭亪鎮橀敃鍌涘珔閺夊牃鏅濈粻鏃堟煙鐎电浠х紒鈾€鍋撻梻渚€娼ф蹇曞緤娴犲鍋傞柟鎵閻撶喐淇婇妶鍛殭闁宠鐗忛埀顒冾潐濞叉ê煤濠婂牆鐒垫い鎺戝濞懷囨煙閼恒儳鐭婇摶鐐淬亜閺嶎偄浠﹂柣鎾存礋閺屻劑寮崶璺烘濡ょ姷鍋為〃濠囧蓟濞戞瑧绡€闁告洦鍋傚Σ鎰版⒑閸濆嫯顫﹂柛鏂跨焸閸┿儲寰勬繛銏㈠枛閹筹繝濡舵径瀣伜@code GL_TEXTURE_EXTERNAL_OES}闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熷▎鈥崇湴閸旀垿宕洪埀顒併亜閹烘垵鈧崵澹?
 * 闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敃鈧粻顖炴倵閿濆骸鏋涢梻鍌ゅ灦閺屻劌鈹戦崱鈺傂﹂梺?{@code sampler2D} 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画闂佹寧娲栭崐褰掑磻鐎ｎ喗鐓涢柛鎰╁妼閳ь剝宕电划濠氬棘濞嗗墽鍞甸梺鍏兼倐濞佳勬叏閸モ晝纾奸柍褜鍓熷畷鍗炩槈濞嗘垵骞橀梻浣告啞閹告槒銇愰崘顔煎偍闁圭虎鍠楅悡鏇㈡倵閿濆骸浜濈€规洖鐬奸埀顒冾潐濞叉鏁幒妤€鐓″璺侯煬濞笺劑鏌涢埄鍏╂垿顢欓幇顓犵瘈闁汇垽娼ф禒婊勩亜閺囥劌骞楅柟渚垮妽鐎靛ジ寮堕幋鐙呯吹闂佽閰ｅ褔骞夐垾宕囨殾闁哄被鍎查悡娑氣偓骞垮劚妤犳悂鐛Δ鍛厽闁规儳鍟块埀顒€娼￠獮鍐潨閳ь剟骞冨▎鎾村殝婵炲牊瀵чˉ澶愭⒑濮瑰洤鐒洪柛顭戝墴瀹曟洟鎮界粙鑳憰闂佹寧绻傞¨鈧紓宥嗙墬閵囧嫰骞掗崱妞惧濠电姴鐥夐妶鍡╀哗缂備浇椴哥敮鈥愁嚕椤掑倹宕夐柕濠忛檮閸犳牜绱撻崒娆戭槮妞ゆ垵鎳樿棟闁汇垺鎮堕埀顑跨窔瀵噣宕煎┑鍡欑崺婵＄偑鍊栭悧妤呫€冮崨顔绢洸闁绘劦鍏欐禍婊堟煙閻戞ê鐏ラ柍褜鍓涚划顖滅矙婢跺鍚嬪璺侯儑閸樻捇鎮峰鍕煉鐎规洘绮撻幃銏ゆ偂鎼达絿鏆?OES 闂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇氶檷娴滃綊鏌涢幇鐢靛帒婵炲樊浜濋弲婵嬫煕鐏炲墽鈽夊ù婊堜憾濮婄粯绗熼崶褍顫╃紓浣割槺閺佽鐣烽弴銏犵缂備焦顭囬崢鎾绘偡濠婂嫮鐭掔€规洘绮撻幃銏ゆ偂鎼达絿鏋冩繝鐢靛█濞佳囶敄閸涱垳涓嶉柣銏犳啞閻撴瑩鏌ｉ幋鐐嗘垹浜搁悽鍨枑闁绘鐗忛惌鎺撴叏婵犲懏顏犳繛鎴犳暬瀹曘劑顢欐穱鎵佸亾閹扮増鈷戦柟绋垮缁岃法绱掗悩铏碍妞ゆ洩缍侀、鏇㈡晲閸愩劋绨奸梻浣告啞閸斿繘寮查埡浣?
 * 闂傚倸鍊搁崐椋庣矆娴ｉ潻鑰块梺顒€绉撮悡鏇㈡煕椤愮姴鍔氱紒鈧崼鐔虹闁糕剝蓱鐏忣參鏌￠崟鈺佸姢闁逞屽墮閸樻粓宕戦幘缁樼厱闁哄洢鍔屾禍鐐烘煛鐏炵喎鍠氬〒濠氭煏閸繃顥炵痪鍓ф暬閺屾稓鈧綆鍋呭畷宀勬煛鐏炵晫啸妞ぱ傜窔閺屾盯骞樼壕瀣棟濡炪値鍋呯换鍫熶繆閹间礁唯闁靛骏绱曟禍?2D FBO 缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇炲€哥壕鍧楁煕閹邦垼鍤嬮柤鏉挎健濮婃椽顢楅埀顒傜矓鐎靛摜涓嶉柡宓偓閺€浠嬫煟濡绲婚柡鍡欏枛閺屽秶绱掑Ο鑽ゅ弳闂佸疇顫夐崹鍧楀箖閳哄懏鍤戞い鎺戝亞閸炶櫣绱撻崒娆掝唹闁稿鎸搁…鍧楁嚋闂堟稑顫嶉梺缁樻尰濞茬喖寮婚悢鍏肩劷闁挎洍鍋撳褎澹嗘禍姝岀疀閹绢垱鏂€濡炪倖姊归弸濠氬礂椤掆偓閳规垿鍨鹃搹顐㈢獩濠?{@link LutRenderer} 闂?LUT闂?
 *
 * <p>婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犳彃霉閿濆懎顥忔繛瀛樼墵閺屾洘绻涜閸燁偊鎮樻繝鍥ㄢ拺闁告挻褰冩禍鐐烘煕閻樿櫕宕岄柛鈹垮灲瀵挳濮€閿涘嫬骞堟俊鐐€栭崝褏寰婇崸妤佸剹鐎光偓閸曨剛鍘介梺缁樻煥閹芥粎绮婚悙鐑樼厸鐎光偓鐎ｎ剛袦闂佺硶鏂侀崜婵嬪箯閸涘瓨鍊绘俊顖濐嚙閺嬫盯姊绘担鍦菇闁糕晛瀚板畷褰掓焼瀹ュ懐顔囬梺鍛婂姌鐏忔瑩寮抽敃鍌涚厽闁硅揪绲鹃ˉ澶愬箚閻斿吋鍋℃繝濠傚暟缁犵増銇勯鍕殲缂佸倹甯為埀顒婄秵閸嬪棝宕㈤挊澶樻富闁靛牆妫欓ˉ鍡欌偓瑙勬礈閺佹槒妫熼梺鎸庢磵閸嬫挻銇勯鈥冲姷妞わ附娼欓埞鎴︽倷閳轰椒澹曞┑鐘殿暯濡插懘宕戦崟顖氱柈閻庢稒蓱閸欏繘鏌嶈閸撶喖寮婚敐鍛傜喐寰勭粙鎸庡創濠碉紕鍋犻～澶嬬箾婵犲偆娼栨繛宸簻缁犱即骞栨潏鍓у矝濠殿喖娲? 闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊绀侀崵顒勬煕閻樺疇澹橀崡閬嶆煙娴兼潙浜伴柡浣稿€块弻娑㈩敃閵堝懏鐎婚梺鍛婃尵閸庛倗鎹㈠☉娆愮秶闁告挆鍕还闂備礁鎼幏瀣磻婵犲洤绠栭柕蹇嬪€曞婵囥亜閺嶎煈娈斿ù婊堢畺閺屾盯鈥﹂幋婵呯凹缂備浇鍩栭悡锟犲箖濡も偓椤繈鎮℃惔锝勬闂?MediaRecorder闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁稿顑夐弻鐔煎级閸喚鐩庣紓鍌氱У閻楃娀骞冨Δ鍛櫜閹肩补鈧彃顥氱紓鍌欑劍閸炶崵绱炴笟鈧濠氭偄閸涘﹦绉堕梺鍛婃寙閸愩劎鍘掔紓鍌氬€搁崐鎼佸磹瑜版帒绠查柛銉墮閽冪喐绻涢幋鐑嗙劯闁绘柨鍚嬮崑鍌炲箹濞ｎ剙鐏柍褜鍓欓…宄邦潖濞差亝鍊婚柍杞扮贰濞兼岸姊洪幖鐐插姌闁告柨鑻埢鎾绘偄閸忓皷鎷虹紓浣割儓濞夋洟鎮橀柆宥嗙厱閻庯綆鍋勬慨宥団偓瑙勬礃閸ㄥ潡鐛鈧畷鐑筋敇閻樿櫕绶梻浣侯攰婢瑰牓骞撻鍡楃筏闁秆勵殔绾惧綊鏌ｉ幇顔煎妺闁抽攱鍨块弻鐔虹矙閹稿孩宕抽梺瀹犳椤︿即濡甸崟顕呮Х闂佺顑嗛幐鍓ф?
 * 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犲綊鏌嶉崫鍕櫣闁活厽顨婇弻娑㈠箛閳轰礁顥嬪┑鐐村灟閸ㄥ綊宕归崒娑栦簻闁哄啫娴傚鎰版煟閹惧崬鐏叉慨濠冩そ瀵剟濡烽敂鐣屽絽闂備礁鎽滈崳銉╁垂瀹曞洤鍨濆┑鐘宠壘缁犺櫕淇婇妶鍕厡闁告ê宕埞鎴︽倷閸欏妫￠梺鎸庡哺閺岋綀绠涢妷褏锛熼梺鐟板级閹倸顕ｉ崼鏇炲瀭妞ゆ棁濮ら鎺楁煟?GL 闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊绀侀崵顒€霉濠婂懎浠ф俊鍙夊姍閹瑩宕崟顐ょ崺婵＄偑鍊栭悧妤冨垝鎼淬劍鏅柣鎰▕濞撳鏌曢崼婵囶棡妞ゃ儱妫濋弻鏇㈠幢韫囨挷澹曢梻鍌欒兌椤牓顢栭崱娑樼闁搞儜鍛闂佸湱鍎ら崹鐔肺ｉ崼鐔稿弿婵°倐鍋撴俊顐ｇ懃閳绘捇鎮烽幍铏杸?M3 闂?LUT **闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画濡炪倖鐗楃粙鎾汇€呴崣澶岀闁糕剝锚閻忊晝绱掗埀顒佺節閸ャ劎鍘搁梺鍛婂姂閸斿孩鏅跺☉銏＄厱閻庯絻鍔屾慨鍌炴煛鐏炵偓绀冪紒缁樼洴瀹曞綊顢欓悷棰佸濠德板€曢幊蹇涘吹瀹€鍕厵妞ゆ牭绲挎禒婊勭箾閹存瑥鐏╃紒鐙欏洦鐓曟い顓熷灥濞呮ê霉閻撳骸鈧悂鈥?*闂?
 * 闂傚倸鍊搁崐鐑芥嚄閸洖绠犻柟鍓х帛閸嬨倝鏌曟繛鐐珔缂佲偓婢跺绻嗛柕鍫濆閸斿秵绻涢崨顖氣枅闁哄备鈧剚鍚嬮幖绮光偓鑼嚬闂佽瀛╅崙褰掑礈閻旂厧钃熸繛鎴欏灩缁犳盯姊婚崼鐔衡槈缂佺姷鎳撻—鍐Χ閸愩劌濮庣紓浣虹帛閿曘垽鐛?M4 闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敃鈧壕鐟懊归悩宸劀缂傚秵鐗曢…鍧楁嚋闂堟稑顫囬梺?A闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁稿顑夐悡顐﹀炊閵娧€鏋旈梺閫炲苯澧柣妤冨Т閻ｇ兘宕奸弴鐐靛幐闂佸憡鍔忛弲顏嗘閿熺姵鈷掑ù锝囶焾閹垿鏌涢幘鏉戝摵鐎规洜鎳撻悾鐑藉炊閳衡偓缁?leica_video_algo闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熷▎陇顕уú顓€佸鈧慨鈧柣姗€娼ф慨锔戒繆閻愵亜鈧牕顔忔繝姘；闁瑰墽绮悡鏇炩攽閻樻彃顏繛鍛礋閺岀喖鐛崹顔句紙閻庢鍠曠划娆撱€佸鈧幃娆撴偨閸濄儱绀堥梻鍌氬€搁崐鍝モ偓姘煎墮鐓ら柕濞у啫鐏婇梺鍐叉惈閹冲繘宕戦崟顖涚厱闊洦娲栫敮璺好归悩灞傚仮闁哄矉缍€缁犳盯寮撮悙鐗堝煕闂備胶顭堥鍡涘箰妤ｅ啯鍋＄憸鏂款潖缂佹ɑ濯撮柛娑橈工閺嗗牓鏌ｉ姀鈺佺仯闁稿鍠栧畷姘跺箳濡ゅ﹥鏅梺缁樺姌鐏忔瑩藝椤撶喓绠鹃悗鐢殿焾鐢爼鏌ｆ幊閸旀垵鐣烽弴鐑嗗悑濠㈣泛顑囬崢閬嶆⒑閸濆嫭澶勬い銊ユ瀵儼銇愰幒鎾跺幈?
 *
 * <p>闂傚倸鍊搁崐椋庣矆娴ｉ潻鑰块梺顒€绉查埀顒€鍊圭粋鎺斺偓锝庝簽閿涙盯姊洪悷鏉库挃缂侇噮鍨堕幃?GL 闂傚倸鍊峰ù鍥х暦閸偅鍙忛柟缁㈠櫘閺佸嫰鏌涘☉娆愮稇闁汇値鍠栭湁闁稿繐鍚嬬紞鎴︽煛鐎ｂ晝绐旈柡灞炬礋瀹曠厧鈹戦幇顓壯囨⒑缂佹ê娴紒鐘崇墵瀵鏁冮埀顒冪亽婵炴挻鍑归崹杈ㄦ櫏闂傚倸鍊搁…顒勫礈閿曞倸绀堥柣鏃傚帶閽冪喖鏌曢崼婵囶棤闂傚嫬瀚…璺ㄦ崉娓氼垱楔闂佺儵鏅涘ù椋庢閹捐纾兼慨姗嗗厴閸嬫捁銇愰幒鎴狀唹闂佹悶鍎洪崜娆戠不?GL 缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇楀亾闁伙絽鍢茶灒閻炴稈鍓濋悘鍐⒑閸濆嫭鍌ㄩ柛銊ョ秺閹€斥攽鐎ｎ偆鍘遍棅顐㈡处閼圭偓绂嶈ぐ鎺撶厓缂備焦蓱閻撱儵鏌嶇憴鍕伌闁诡喒鏅犻幊鐘活敆閸屻倕鏁界紓鍌氬€风拋鏌ュ磻閹炬剚鐔嗙憸宥咃耿鐎圭挶nk #onFrameAvailable} 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画濡炪倖鐗楃粙鎾汇€呴崣澶岀瘈闂傚牊绋掗悞楣冩煥濠靛棭妲哥紒鐘垫嚀闇夐柨婵嗘噺閹插憡銇勯弬鎸庡殗婵﹥妞藉畷顐﹀礋椤掑偆妲洪梻浣烘嚀閸熷灝煤椤撶偟鏆﹂柟杈剧畱缁犲鎮归崶顏勭毢妞ゆ柨锕幃妤呯嵁閸喖濮庡┑鐐茬湴閸斿矂鍩㈤幘璇参ч柛鈩冪懅椤旀洟鏌ｆ惔锝嗘毄妞ゎ厼鐗撻悗椋庣磽閸屾艾鈧悂鎮ч崨鏉戠闁规儼妫勯弰銉╂煃?
 */
public final class PreviewGlPipeline {

    private static final String TAG = "MCAM_PREVIEW_GL";

    /** OES 闂?2D 闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊绀侀崵顒勬煕濞嗗繐鏆ｉ柣娑卞櫍瀹曞崬螣閾忓湱鐛梺璇插嚱缂嶅棝宕戦崒姘兼僵闁挎洖鍊归埛鎴犳喐閻楀牆绗掑ù婊€鍗抽弻娑㈡偐閹颁焦鐣奸悗鍨緲閿曘儳鎹㈠┑鍡╂僵妞ゆ挾濮撮獮姗€姊洪懡銈呮瀾闁荤喆鍎抽埀顒佸嚬閸撴稑顕ユ繝鍕＜婵☆垵鍋愰鏇㈡⒑閸涘﹣绶遍柛鐘崇墪闇夋い鏇楀亾闁哄备鍓濋幏鍛村传閵夋剬鍛亾鐟欏嫭绀堥柛妯犲洤鐓橀柟杈剧畱楠炪垺鎱ㄥ璇蹭壕闂佽桨绶℃禍顏勵潖缂佹ɑ濯村〒姘煎灣閸旂顪冮妶鍡楃仴婵☆偅顨婇敐鐐测攽鐎ｎ€晠鏌曟径瀣闁稿繒鍋撳Λ鍐ㄧ暦閵娾晩鏁婇梻鍌涙綑閹藉姊婚崒娆掑厡缁绢厼鐖煎畷婊冣攽鐎ｃ劉鍋撻崘顔煎窛妞ゆ牗姘ㄧ粵蹇涙⒑缁夊棗瀚峰▓鏇㈡煟閹惧銆掗柍褜鍓欑粻宥夊磿闁秴绠犻幖绮规閺嬫棃鏌嶉崫鍕殶缁炬儳銈稿鍫曞醇濞戞ê顬嬬紓浣哄Х閸嬨倝寮婚悢鍏兼優妞ゆ劑鍊楅悿鍕旈悩闈涗沪闁圭懓娲悰顕€骞掑Δ鈧粻锝嗙節闂堟稒顥滈梺鍙夌矌缁辨捇宕掑顑藉亾妞嬪海鐭嗗〒姘ｅ亾鐎殿喚鏁婚、妤呭焵椤掑嫧鈧棃宕橀钘夌檮婵犮垹鍘滈弲婊堟儎椤栨氨鏆︾紒瀣嚦閺冣偓閹峰懘姊归幇顓炰簼婵犵數濮烽弫鎼佸磻濞戞娑樷枎閹惧啿鐎悷婊呭鐢宕?LUT 闂傚倸鍊搁崐鎼佸磹妞嬪孩顐介柨鐔哄Т閻鐓崶銊︾缂佽翰鍊濋弻銈吤圭€ｎ偅鐝栭梺鍛婎殕瀹€鎼佸箖濡ゅ懏顥堟繛鎴炵懄閸犳劕鈹戦埥鍡椾航闁搞劍濞婇獮澶岀矙鎼存挻鏂€闂佸壊鍋嗛崳銉ヮ焽閻斿皝鏀芥い鏃傜摂閻掔偓绻涙径瀣灱缂?*/
    private static final String OES_VERT =
            "attribute vec4 aPosition;\n"
                    + "attribute vec2 aTexCoord;\n"
                    + "varying vec2 vTexCoord;\n"
                    + "uniform mat4 uTexMatrix;\n"
                    + "void main() {\n"
                    + "  gl_Position = aPosition;\n"
                    + "  vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;\n"
                    + "}\n";

    /**
     * LUT 闂傚倸鍊搁崐鎼佸磹閹间礁纾归柟闂寸閻ゎ噣鏌熼幆鐗堫棄闁哄嫨鍎甸弻鈥愁吋鎼粹€冲闂佽桨绀侀敃锕傚焵椤掆偓閸樻粓宕戦幘缁樼厱闁哄洢鍔屾晶顕€鏌涢幙鍐ㄥ籍婵﹥妞藉畷銊︾節閸愵煈妲遍梻浣稿閻撳牓宕滈悢鐓庢槬闁逞屽墯閵囧嫰骞掗崱妞惧闂備焦瀵уú锔界椤忓牏宓侀柛鎰╁妷閺嬪酣鏌熼幑鎰彧鐎规挸绉撮—鍐Χ閸℃ê鏆楅梺鍝ュУ閹稿墽鍒掓繝鍥ㄥ€婚柤鎭掑劗閹锋椽姊洪悡搴ｇШ闁稿锕ら…鍥箛椤旇棄鏋戦梺鍝勵槸閻忔繈寮冲▎鎾寸厓閻犲洩灏欐晥濡ょ姷鍋炵敮鎺曠亙婵炶揪缍€椤鎮甸锝囩瘈婵炲牆鐏濋弸鐔兼煥閺囨娅婄€规洘绮岄～婵嬪礈娴ｇ绲?闂傚倸鍊搁崐椋庣矆娴ｉ潻鑰块梺顒€绉撮悡鏇㈡煕椤愮姴鍔氱紒鈧崼鐔虹瘈闂傚牊绋撴晶娑氣偓?婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀閽冪喖鏌曟繛鐐珦闁轰礁瀚伴弻娑樷槈濞嗘劗绋囩紓浣哄У閻楁绌辨繝鍥ч柛娑卞枛濞咃絿绱撴担鎻掍壕闂佸憡鍔︽禍鏍磻閹捐崵宓侀柛顭戝枛婵酣姊洪悷鏉挎毐闂佸府缍侀弫鎰版倷閻戞ɑ娅滈梺鍛婁緱娴滄繈锝炲澶嬧拺闁革富鍙€濡炬悂鏌涢妸褍顣肩紒鍌氱Ч楠炲棜顦柡鈧禒瀣厽闁归偊鍓欑痪褔鏌ㄥ☉娆愨拻缂佽鲸甯楀蹇涘Ω閿旂虎妲梺杞扮閻楀﹥绌辨繝鍥ч柛娑卞枛濞呫倝姊虹粙娆惧剳濠电偐鍋撻梺鍝勬湰閻╊垶宕洪崟顖氱闁绘劦鍓涢弳锔剧磽閸屾艾鈧摜绮旂€靛憡宕叉慨妞诲亾鐎殿喖顭烽崹楣冨箛娴ｅ憡鍊梻浣告啞娓氭宕伴弽顓勫洭鍩℃担鍙夋杸闂佸疇妫勫Λ妤佺濠婂嫪绻嗘い鎰剁悼閹冲啯銇?缂傚倸鍊搁崐鎼佸磹閹间礁纾归柟闂寸劍閸嬪鈹戦悩韫抗闁挎繂顦粻鎶芥煙閻愯棄濡肩紓宥咃工閻ｇ兘宕￠悙鈺傤潔濠?
     *
     * <p>闂傚倸鍊搁崐椋庢濮橆剦鐒界憸宥堢亱濠电偛妫欓幐鍝ョ矆婢舵劖鐓欓柣鎴炆戦埛鎰版倵濮橆剦鐓奸柡宀嬬秮瀵剟骞愭惔銏犳瀾婵＄偑鍊愰弲婵嬪礂濮椻偓瀵顓奸崼顐ｎ€囬梻浣告啞閹歌顫濋妸褍鍨濇繛鍡樺姉缁♀偓闂佹悶鍎滈崶褎鏆梻鍌欑窔濞佳嚶ㄩ埀顒傜磽閸屾稒鐨戦柛鎺撳浮椤㈡盯鎮欑€电骞楅梻浣虹帛閺屻劑骞夐敍鍕棜闁煎鍊楃壕濂告煃瑜滈崜姘辩箔閻旂厧鐒垫い鎺戝缁犳牕螖閿濆懎鏆為柛瀣姍閹綊宕惰濡﹢鏌曟径鍡樻珕闁绘挻鐟╅幃妤€鈽夊▎妯煎姺缂備胶濮甸敃銏ゅ蓟閳╁啫绶為幖绮瑰閹惧墎纾?thyme 闂?{@code SENSOR_ORIENTATION = 90}闂?
     * 婵?SurfaceTexture 闂?{@code getTransformMatrix()} 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画濡炪倖鐗楃粙鎾汇€呴崣澶岀闁糕剝锚閻忥妇鈧娲栧鍫曞箞閵娿儙鐔煎锤濡も偓閹界敻鏌?闂傚倸鍊搁崐鐑芥嚄閸洖纾块柣銏㈩焾閻ょ偓绻涢幋娆忕仼缂佺姷鍠栭弻宥夊Ψ閿旂晫浼囬梺琛″亾闁挎洖鍊归悡?闂?缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇炲€哥壕鍧楁煕閹邦垼鍤嬮柤鏉挎健濮婃椽顢楅埀顒傜矓鐎靛摜涓嶉柡宓偓閺€浠嬫煟濡搫绾ч柟鍏煎姍閹顫濋澶嬧枅闂佸搫鑻粔鐑铰ㄦ笟鈧弻娑㈠箻鐎靛憡鍣板銈冨灪閻熴劎绮诲☉妯锋婵炲棙鍔栭悵鏍⒒娓氣偓閳ь剛鍋涢懟顖涙櫠鐎电硶鍋?
     * 闂傚倸鍊峰ù鍥敋瑜嶉湁闁绘垼妫勯弸渚€鏌熼梻瀵割槮缂佺姷濞€閺岀喖鎮欓鈧崝璺衡攽椤旇棄鈻曢柡灞剧☉閳诲氦绠涢敐鍠帮箑顪冮妶鍡樼濞存粌鐖煎濠氭晲閸涘倻鍠栧畷顐﹀礋椤掍胶妲繝鐢靛Х椤ｄ粙宕滃┑鍥╃濠电姴娲ら拑鐔哥箾閹存瑥鐏柡鍛叀閺屾盯骞囬埡浣割瀳濡炪値鍓欓鍛粹€旈崘顔嘉ч柛鈩冾殘娴犳潙鈹戦悙棰濆殝濠碘€虫川閸掓帒鈻庨幇顒傜獮闂佸綊鍋婇崜娑㈠礉閿曗偓椤啴濡堕崱妤冪懆闂佺锕ょ紞濠傜暦?闂?*婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犱即鏌涘┑鍕姢闁活厽鎸搁—鍐偓锝庝簼閹癸綁鏌ｉ鐐搭棦闁诡喗顨婇弫鎰償閳ユ剚娼介梺璇插閼归箖鈥﹂悜钘夎摕闁靛鍎弨浠嬫煕閳╁喛渚涙俊顐ゅ仱閺岀喖顢涘鍐╃亪闂佸搫鐭夌徊楣冨箚閺冨牊鏅查柛鈩冾殕閻ｎ剟姊绘担鍛婃喐闁哥姴閰ｅ畷顖炲锤濡や胶鐣抽梻鍌欒兌绾爼宕滃┑鍫㈢煓闁瑰濮锋稉宥夋煥濠靛棭妲归柣鎾寸懇濮婃椽顢橀妸褏绐楃紓浣靛妺缁瑩寮婚敐澶嬪亜闁哄鍨规导鍫ユ⒑鐠団€虫灍闁挎洏鍨介獮鍐ㄢ枎閹炬潙娈ゅ銈嗗笒閸嬪棝宕崜浣虹＝闁稿本鐟ㄩ崗灞解攽閻愨晛浜鹃梻浣姐€€閸嬫捇寮堕崼姘珖闁活厽鐟ラ…鍧楁嚋闂堟稑顫岄梺缁樺笒閻忔岸濡甸崟顖氱闁瑰瓨绻嶆禒楣冩⒑閹肩偛鈧洟鏁冮鍫濈畺婵°倕鎳忛ˉ鍫熺箾閹寸偟鎳冮柡鍡楃墦濮婄儤瀵煎▎鎴犘滄繛瀛樼矊閻栫厧顕ｆ繝姘櫢闁绘灏欓敍婊冣攽閻樿宸ラ悗姘煎墮閳绘挸鐣濋崟顑芥嫼?*闂?
     * 缂傚倸鍊搁崐鎼佸磹閹间礁纾归柣鎴ｅГ閸婂潡鏌ㄩ弴鐐测偓鍝ョ不閺夊簱鏀介柣妯虹－椤ｆ煡鏌涙繝鍛【妞ゎ叀娉曢幑鍕传閸曞灚顔勯梻浣虹帛鐢帡鏁冮鍕靛殨闁割偅娲栭柋鍥ㄧ箾閹寸伝顏堚€栨径宀€纾?M5 闂傚倸鍊搁崐宄懊归崶顒婄稏濠㈣埖鍔曠粻姘舵倶閻愭彃鈷旀い鈺佸级缁绘繃绻濋崒姘闂佽崵鍠栭崑濠傤焽閵娾晜鐓冪憸婊堝礈閻斿鍤曢柤濮愬€撳▽顏堟煟閿濆懏婀版繛鍫熸礋濮婃椽鏌呴悙鑼跺濠⒀屽櫍閺屻劑寮村Ο铏逛紙閻庤娲忛崝鎴濐嚕閸洖绠ｉ柣娆屽亾婵″弶鎸冲缁樻媴缁涘缍堝銈嗘⒐閻楃姴鐣烽弶璇炬棃宕ㄩ闂存偅闂傚倷绶￠崜娆戠矓閻㈠憡鍋傞柣鏂垮悑閻撳繘鐓崶銊︾妞ゅ骸鐭傞弻锝夊箻閸愬弶鍊紓浣虹帛閻╊垶骞婇弽顓炵厸濞撴艾娲﹀В澶岀磽閸屾瑧顦︽い鎴濇嚇钘濋柟娈垮枟瀹曞弶绻濋棃娑欏濠殿垱鎸抽弻褑绠涘鍏肩秷闂佸摜鍠愬娆撳煘閹达箑鐓￠柛鈩冦仦缁ㄥ吋绻濋姀銏″殌婵☆偅鐟╅獮鍫ュΩ閳轰胶顔掑銈嗘閸嬫劙宕濋敃鈧—鍐Χ閸℃鐟愮紓浣插亾濞达綀娅ｉ崡姘旈敐鍛殲闁?
     *
     * <p>婵犵數濮烽弫鎼佸磿閹寸姴绶ら柦妯侯棦瑜版帒纾奸柣鎰皺閻涖儱鈹戞幊閸婃洟宕鐐茬婵犲﹤鐗婇悡鏇熴亜閹板墎绋荤紒鈧崘顔界厸闁告粈绀佹晶顖炴煙娓氬灝濡兼い顐ｇ矒瀹曞崬螖閳ь剛绮昏ぐ鎺撶厵妞ゆ牗绮岄弸搴ㄦ煃鐟欏嫬鐏撮柟顔规櫅閳诲氦绠涢幙鍐ф偅濠电姵顔栭崰鏍囨导鏉戠疄闁靛ě鍕瀭闂佸憡娲栭悘姘舵偪娓氣偓濮婅櫣鎷犻垾铏亪闂佺粯鐗滈崢褔鎮鹃悜钘夌闁绘劕绉靛褰掑箯閸涘瓨鎯為柛蹇擃槹閻庢悂姊婚崒姘偓椋庣矆娓氣偓楠炴牠顢曢妶鍥╃厠闂佸搫顦伴崵姘洪鍕幯囨煕閳╁啰鎳愭繛鏉戝閳规垿鎮欓弶鎴犱桓闂佽崵鍟欓崶褏鍘洪梺鍝勫暙閻楀﹪鎮￠崘顏呭枑婵犲﹤鐗嗙粈鍫熺箾閸℃ɑ灏柣鎾寸箞楠炴牕菐椤掆偓婵″ジ鏌ｈ箛鏂库枙闁哄睙鍡欑杸闁挎繂鎳嶇花浠嬫⒑闂堟稓澧曢柕鍫熸倐瀵鏁愰崱妯哄妳闂侀潧鐗嗙€涒晝绱為崼銏㈢＜闁绘劦鍓氱欢鑼磼婢跺矈妫庨柣蹇擃儔濮婅櫣鍖栭弴鐐测拤闁藉啫宕埞鎴︻敊閻ｅ瞼鐓侀梺闈涙搐鐎氫即鐛幒妤€绠ｆい鏍ㄨ壘椤姷绱撻崒娆掝唹闁稿鎹囬弻娑㈠箻閺夋垶鐎琧ode uTexRotate}闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熷▎鈥崇湴閸旀垿宕洪埀顒併亜閹烘垵鈧崵澹?
     * 闂?90闂?婵犵數濮烽弫鎼佸磻閻斿澶愬箛閺夎法锛涢梺褰掑亰閸樹粙宕ｈ箛娑欑厽闁靛繈鍩勯悞鍓х磼閳ь剚寰勯幇顓犲幈濠电偞鍨堕悷锔剧礊閹达附鈷掗柛灞诲€曢悘锕傛煛鐏炵偓绀冪紒缁樼洴瀹曞綊顢欓悡搴渐闂傚倸鍊搁…顒勫礈閿曞倸绀堟繛鎴炵椤洟鏌熼悜姗嗘當缂侇偄绉归弻宥堫檨闁告挾鍠栭獮鍐樄鐎殿喗鎸虫慨鈧柍銉ュ暱婢瑰秹姊绘担铏广€婇柛鎾寸箞閳ワ箓宕堕鈧悡婵嬫煛閸屾氨姘ㄩ柡鈧禒瀣厽婵☆垵顕х徊濠氭煛鐎ｃ劌鈧繈寮诲☉銏犳闁告繂瀚竟鏇犵磽閸屾艾鈧悂宕愰悜鑺ュ€块柨鏇炲€搁拑鐔兼煏婵炵偓娅撻柡浣稿閺屾盯骞囬棃娑欑亪闂佺粯甯掗悘姘跺Φ閸曨垰绠抽柛鈩冦仦婢规洟姊绘担渚劸闁挎洩绠撳鏌ヮ敃閿曗偓缁犳煡鏌曡箛瀣偓鏇㈠礃閳ь剙顪冮妶鍡樺暗闁稿绋戦锝呯暋闁附瀵岄梺闈涚墕濡稒鏅堕鍌滅＜妞ゆ棁鍋愰悞鍝モ偓瑙勬礈閺佸寮婚崱妤婂悑闁糕剝鐟ラ獮鍫ユ⒒娴ｇ儤鍤€妞ゆ洦鍘介幈銊╁级閹寸姵鐦撶紓鍌氬€搁崐鎼佸磹閸濄儳鐭撻悗闈涙憸閻捇鏌ｉ悢绋款棆闁哄棴绠撻弻銊モ攽閸℃ê鏅甸梺缁樻⒒閸庛倗鈧碍宀搁弻鐔虹磼濡櫣顑傞梺鍛婄箓闁帮絽顫忕紒妯诲闁荤喖鍋婇崵瀣磽娴ｅ壊鍎愰柛銊ュ缂傛挻绂掔€ｎ亞鐫勯梺绋挎湰缁酣鎮鹃懜鐢电瘈闁靛骏绲剧涵楣冩煠濞茶鐏︾€殿喗鎮傚畷濂稿Ψ閿旀儳骞愬┑鐘灱濞夋盯鏁冮敂鐣岊浄闁靛繈鍊栭悡鏇㈡煙閸撗勫殌濞存粌婀辩槐鎺撴綇閵娿儳鐟插┑鐐靛帶缁绘﹢宕洪埄鍐╁闁搞儯鍎遍悘鏌ユ煛鐏炵晫啸妞ぱ傜窔閺屾盯骞樼€靛憡鍒涙繝纰樷偓鎰佸殶闁逞屽墾缂嶅棝宕滃璁圭稏?
     * 闂傚倸鍊搁崐椋庣矆娴ｉ潻鑰块梺顒€绉查埀顒€鍊圭粋鎺斺偓锝庝簽閿涙盯姊虹憴鍕缂佸鍠涢妵鎰板箳閹惧厖姹楁俊鐐€栧濠氬储瑜庨幈銊ヮ吋閸モ晝锛濇繛杈剧秬椤曟牕鈻撻弮鈧妵鍕晜閽樺妫嗛梺閫炲苯澧伴柡浣规倐瀹曘垼顦归柨婵堝仜閳规垹鈧絽鐏氶弲銏ゆ⒑闁偛鑻晶鎾煏閸℃鏆欓柍钘夘樀婵偓闁挎稑瀚獮?M3 闂?闂傚倸鍊风粈浣规櫠閻ｅ苯鍨濇い鏍ㄧ啲閼?0 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁嶉崟顒佹闂佹悶鍎洪崜娆戝瑜版帗鐓涚€规搩鍠栭幊蹇撯枔閸忚偐绠鹃柟鐐綑閻掑綊鏌涚€ｎ偅宕岄柡灞稿墲閹峰懘宕妷鎰屽應鍋撶憴鍕闁靛牆鎲℃穱濠囨倻閽樺）銊╂煏閸繃鎼愰柛銈庡墴濮婄粯鎷呴崨濠冨創濡炪倧瀵岄崹鍫曞箖瑜斿畷鍗炍旂€ｎ厸鍋撻崸妤佲拺妞ゆ巻鍋撶紒澶嬫尦瀵憡绗熼埀顒勫蓟閺囥垹閱囨繝鍨姈鏁堥梻浣侯焾妤犲摜绮旇ぐ鎺戣摕婵炴垯鍨归崡鎶芥煏婵炲灝鍔氭い顐簽缁?uTexRotate=0闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熷▎陇顕уú顓€佸鈧慨鈧柣姗€娼ф慨?
     */
    private static final String LUT_VERT =
            "attribute vec4 aPosition;\n"
                    + "attribute vec2 aTexCoord;\n"
                    + "varying vec2 vTexCoord;\n"
                    + "uniform float uTexRotate;\n"
                    + "void main() {\n"
                    + "  gl_Position = aPosition;\n"
                    + "  vec2 t = aTexCoord;\n"
                    + "  if (uTexRotate > 0.5 && uTexRotate < 1.5) {\n"
                    + "    t = vec2(t.y, 1.0 - t.x);\n"
                    + "  } else if (uTexRotate > 1.5 && uTexRotate < 2.5) {\n"
                    + "    t = vec2(1.0 - t.x, 1.0 - t.y);\n"
                    + "  } else if (uTexRotate > 2.5) {\n"
                    + "    t = vec2(1.0 - t.y, t.x);\n"
                    + "  }\n"
                    + "  vTexCoord = t;\n"
                    + "}\n";

    private static final String OES_FRAG =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision highp float;\n"
                    + "uniform samplerExternalOES uTexture;\n"
                    + "uniform int uDetail; uniform vec2 uTexel;\n"
                    + "varying vec2 vTexCoord;\n"
                    // Luma adaptation of AMD FidelityFX FSR1 RCAS (MIT, assets/licenses/FidelityFX-FSR.txt).
                    + "float luma(vec3 c) {return dot(c,vec3(.2126,.7152,.0722));}\n"
                    + "float sampleY(vec2 p) {return luma(texture2D(uTexture,p).rgb);}\n"
                    + "vec2 tapY(float y, float v, float spatial) {\n"
                    + "  float weight=spatial*(1.0-smoothstep(0.018,0.095,abs(v-y)));\n"
                    + "  return vec2(v*weight,weight);\n"
                    + "}\n"
                    + "void main() {\n"
                    + "  vec3 c=texture2D(uTexture,vTexCoord).rgb;\n"
                    + "  if(uDetail != 0) {\n"
                    + "    vec2 dx=vec2(uTexel.x,0.0), dy=vec2(0.0,uTexel.y);\n"
                    + "    float n=sampleY(vTexCoord+dy),s=sampleY(vTexCoord-dy);\n"
                    + "    float e=sampleY(vTexCoord+dx),w=sampleY(vTexCoord-dx),y=luma(c);\n"
                    // Range-weighted luminance filtering within this frame avoids motion trails.
                    + "    vec2 acc=vec2(y,1.0)+tapY(y,n,0.84)+tapY(y,s,0.84)+tapY(y,e,0.84)+tapY(y,w,0.84);\n"
                    + "    acc+=tapY(y,sampleY(vTexCoord+dx+dy),0.60)+tapY(y,sampleY(vTexCoord+dx-dy),0.60);\n"
                    + "    acc+=tapY(y,sampleY(vTexCoord-dx+dy),0.60)+tapY(y,sampleY(vTexCoord-dx-dy),0.60);\n"
                    // A wider binomial-weighted low-pass recovers mid-scale contrast. Limit edge
                    // recovery to the local range with a small allowance for thin strokes.
                    + "    vec2 ax=2.0*dx, ay=2.0*dy;\n"
                    + "    vec4 sides=vec4(sampleY(vTexCoord+ax),sampleY(vTexCoord-ax),sampleY(vTexCoord+ay),sampleY(vTexCoord-ay));\n"
                    + "    vec4 corners=vec4(sampleY(vTexCoord+ax+ay),sampleY(vTexCoord+ax-ay),sampleY(vTexCoord-ax+ay),sampleY(vTexCoord-ax-ay));\n"
                    + "    float low=(36.0*y+30.0*dot(sides,vec4(1.0))+25.0*dot(corners,vec4(1.0)))/256.0;\n"
                    + "    float lo2=min(min(sides.x,sides.y),min(sides.z,sides.w)), hi2=max(max(sides.x,sides.y),max(sides.z,sides.w));\n"
                    + "    float contrast=max(hi2,y)-min(lo2,y);\n"
                    + "    float edgeWeight=smoothstep(0.022,0.090,contrast);\n"
                    + "    float headroom=min(0.040,0.16*contrast);\n"
                    + "    float restored=clamp(y+clamp(1.95*(y-low),-0.15,0.15),min(lo2,y)-headroom,max(hi2,y)+headroom);\n"
                    + "    float denoised=y+clamp(acc.x/acc.y-y,-0.035,0.035);\n"
                    + "    c+=mix(denoised,restored,edgeWeight)-y;\n"
                    + "    if(uDetail == 2) {\n"
                    + "    float lo=min(min(n,s),min(e,w)),hi=max(max(n,s),max(e,w));\n"
                    + "    float span=max(hi,y)-min(lo,y), sum=n+s+e+w;\n"
                    + "    float noise=clamp(abs(0.25*sum-y)/max(span,0.0001),0.0,1.0);\n"
                    + "    float limit=min(min(lo,y)/max(4.0*hi,0.0001),(1.0-max(hi,y))/max(4.0*(1.0-lo),0.0001));\n"
                    + "    float k=-min(limit,0.1875)*0.75*(1.0-0.5*noise)*smoothstep(0.012,0.050,span);\n"
                    + "    float sharpened=(y+k*sum)/(1.0+4.0*k);\n"
                    + "    float delta=clamp(clamp(sharpened,min(lo,y),max(hi,y))-y,-0.0235,0.0235);\n"
                    + "    c=clamp(c+delta,0.0,1.0); }\n"
                    + "  }\n"
                    + "  gl_FragColor=vec4(c,1.0);\n"
                    + "}\n";

    private final Context app;
    private final HandlerThread glThread;
    private final Handler glHandler;

    private volatile VideoStamp stamp;
    private StampOverlay overlay;
    public void setStamp(VideoStamp next){stamp=next;}
    private void drawStamp(int x,int y,int w,int h){
        VideoStamp current=stamp;
        if(current==null||w<=0||h<=0)return;
        if(overlay==null){
            try{overlay=new StampOverlay();overlay.init();}
            catch(RuntimeException e){stamp=null;SessionStats.event("水印预览不可用",e);return;}
        }
        GLES20.glViewport(x,y,w,h);
        overlay.draw(current,w,h);
    }
    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;

    private int oesProgram;
    private int oesTexture;
    private int oesUSampler;
    private int detailUniform, texelUniform;
    private volatile boolean exposureAssist;
    public static final int DETAIL_OFF = 0, DETAIL_NATURAL = 1, DETAIL_SHARPEN = 2;
    private volatile int videoDetail;
    private boolean encoderOutput;
    private long encoderFrames,encoderTime,encoderMax;
    private volatile long firstEncoderFrame;
    private final com.miuicam.recorder.engine.StreamTiming encoderInputs=
            new com.miuicam.recorder.engine.StreamTiming("video.inputRate",true);
    private volatile boolean encoderInputClosed;

    public void pauseTiming(boolean paused) { encoderInputs.pause(paused); }
    public void finishEncoderInput() { encoderInputClosed = true; }

    public long firstEncoderFrameNanos() { return firstEncoderFrame; }

    public void setVideoDetail(int mode) { videoDetail = mode; }
    public void setExposureAssist(boolean enabled) { exposureAssist = enabled; }

    /** The encoder gets its own input so recording can outlive the view. */
    public Surface startEncoder(Surface target, int w, int h, int inputW, int inputH, int detail, boolean sensorRealtime,
                                LutEffect effect) throws Exception {
        String lutAsset=effect.active()?effect.asset():null;
        java.util.concurrent.FutureTask<Surface> init = new java.util.concurrent.FutureTask<>(() -> {
            encoderOutput = true;
            videoDetail = detail;
            outputSurface = target;
            width = w;
            height = h;
            if (!initEgl() || !ensureWindowSurface() || !initOesProgram())
                throw new IllegalStateException("Cannot create recording EGL surface");
            if(stamp!=null){overlay=new StampOverlay();overlay.init();}
            if(tone!=null && tone.active()){
                try{
                    toneGpu=new com.miuicam.recorder.tone.ToneGpu(app,OES_VERT,OES_FRAG);
                    toneGpu.prepareEncoder(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,w,h,
                            tone.style().has(com.miuicam.recorder.tone.ToneEngine.LOCAL));
                }catch(Exception e){
                    tone.fail();
                    Log.w(TAG,"ATE prepare failed, retaining the regular GL path",e);
                }
            }
            if (lutAsset != null) {
                lutRenderer = new LutRenderer();
                if (!recreateMidFbo() || !lutRenderer.init(app,lutAsset,LUT_VERT,effect.cube))
                    throw new IllegalStateException("Cannot initialize recording LUT " + lutAsset);
                lutRenderer.setSourceTexture(midTexture, w, h);
                // Validate a real draw in this encoder context before recorder.start().
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);
                GLES20.glViewport(0,0,w,h);
                lutRenderer.draw(effect.fraction(),false);
                if (GLES20.glGetError()!=GLES20.GL_NO_ERROR)
                    throw new IllegalStateException("Recording LUT draw failed");
                Log.i(TAG, "Recording LUT: " + effect);
            }
            cameraTexture = new SurfaceTexture(oesTexture);
            cameraTexture.setDefaultBufferSize(inputW, inputH);
            cameraSurface = new Surface(cameraTexture);
            running = true;
            cameraTexture.setOnFrameAvailableListener(st -> {
                if (!running) return;
                st.updateTexImage();
                inputCount++;
                if (encoderInputClosed) return;
                long entered=System.nanoTime();
                st.getTransformMatrix(texMatrix);
                // SurfaceTexture includes the preview rotation. The encoder uses
                // sensor-order pixels and a track orientation hint. Keep the
                // producer crop, undo the display rotation and flip GL's Y axis.
                float u0 = texMatrix[12] + Math.min(0f, texMatrix[0]) + Math.min(0f, texMatrix[4]);
                float v1 = texMatrix[13] + Math.max(0f, texMatrix[1]) + Math.max(0f, texMatrix[5]);
                float spanU = Math.abs(texMatrix[0]) + Math.abs(texMatrix[4]);
                float spanV = Math.abs(texMatrix[1]) + Math.abs(texMatrix[5]);
                android.opengl.Matrix.setIdentityM(texMatrix, 0);
                texMatrix[0] = spanU;
                texMatrix[5] = -spanV;
                texMatrix[12] = u0;
                texMatrix[13] = v1;
                // Apply in sensor orientation before the metadata rotation and output stamp.
                float sx=Math.min(1f,(float)w*inputH/(h*inputW));
                float sy=Math.min(1f,(float)h*inputW/(w*inputH));
                texMatrix[12]+=spanU*(1-sx)*.5f;
                texMatrix[13]-=spanV*(1-sy)*.5f;
                texMatrix[0]*=sx;
                texMatrix[5]*=sy;
                if (lutRenderer != null) GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, midFbo);
                GLES20.glViewport(0, 0, width, height);
                drawCameraTexture();
                if (lutRenderer != null) {
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
                    lutRenderer.draw(effect.fraction(), false);
                }
                drawStamp(0,0,width,height);
                long frameTimestamp = st.getTimestamp();
                encoderInputs.frame(frameTimestamp);
                android.opengl.EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, frameTimestamp);
                if (!swapChecked()) return;
                if (firstEncoderFrame == 0) {
                    long now = System.nanoTime();
                    // Default SurfaceTexture output carries sensor time. On REALTIME
                    // cameras convert boottime to the monotonic clock used by the WAV.
                    firstEncoderFrame = sensorRealtime && frameTimestamp > 0
                            ? frameTimestamp + (now - android.os.SystemClock.elapsedRealtimeNanos()) : now;
                 }
                long elapsed=System.nanoTime()-entered;
                measureDraw(encoderFrames+1L,elapsed,true);
                encoderTime+=elapsed;encoderMax=Math.max(encoderMax,elapsed);
                if(++encoderFrames%90==0){
                    SessionStats.put("video.glMeanMs",encoderTime/(encoderFrames*1e6));
                    SessionStats.put("video.glMaxMs",encoderMax/1e6);
                }
            }, glHandler);
            return cameraSurface;
        });
        glHandler.post(init);
        return init.get(3, java.util.concurrent.TimeUnit.SECONDS);
    }
    private int oesUTexMatrix;
    private int oesAPosition;
    private int oesATexCoord;

    /** 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犲綊鏌嶉崫鍕櫣闁活厽顨婇弻娑㈠箛閳轰礁顥?FBO闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熼悜姗嗘畷闁稿鍊濋幃妤€鈽夊Ο濡?闂傚倸鍊搁崐椋庣矆娴ｉ潻鑰块梺顒€绉撮悡鏇㈡煕椤愮姴鍔氱紒鈧崼鐔虹闁糕剝蓱鐏忣參鏌￠崟鈺佸姦闁诡喗锕㈤幃娆撴濞戞顥氬┑鐐茬摠閸ゅ酣宕愰弽顐ｅ床婵炴垯鍨归獮銏′繆椤栨繍鍤欑痪鏉跨Т閳规垿鎮欓崣澶婄彅缂備胶绮换鍫濐嚕婵犳艾惟闁靛鍨洪～宥呪攽閳藉棗鐏犻柣蹇旂箞椤㈡棃顢橀姀鈾€鎷洪梺鍛婄缚閸庨亶寮抽柆宥嗙厱閻庯綆鍋呭畷灞炬叏婵犲啯銇濈€规洦鍋婃俊鐑藉Ψ閹扳晛鐏查柡灞剧⊕缁绘繈宕ㄩ鐐村劒闂?LutRenderer闂?*/
    private int midTexture;
    private int midFbo;
    private int midProgram;

    private LutRenderer lutRenderer;
    private SurfaceTexture cameraTexture;
    private volatile int previewDataSpace;
    private volatile com.miuicam.recorder.tone.ToneEngine tone;
    private com.miuicam.recorder.tone.ToneGpu toneGpu;
    public void setTone(com.miuicam.recorder.tone.ToneEngine value){tone=value;}
    public int previewDataSpace() { return previewDataSpace; }
    private Surface cameraSurface;
    private Surface outputSurface;
    private int width;
    private int height;
    /**
     * Mid-FBO dimensions: the ROTATED camera frame. With a 90-degree source
     * rotation these are (height, width) swapped. Kept separate from width/height
     * because the OES pass must be 1:1 -- drawing a portrait frame into a
     * landscape FBO is what made the preview blurry.
     */
    private int midW;
    private int midH;
    /**
     * Producer buffer size for the camera SurfaceTexture, set in start().
     * Must be known BEFORE the camera is opened: a fresh SurfaceTexture
     * defaults to 1x1, and the camera writing into that gets upscaled.
     */
    private int bootBufferW;
    private int bootBufferH;

    private volatile boolean running;
    private final float[] texMatrix = new float[16];
    private volatile int maxTextureSize;
    private volatile boolean comparing;
    public int textureLimit(){return maxTextureSize;}
    public void compare(boolean on){comparing=on;}
    private volatile float lutStrength = 1.0f;

    /**
     * 濠电姷鏁告慨鐑藉极閸涘﹥鍙忕€广儱顦粈瀣亜閹扳晛鐒烘繛鍏兼礃缁绘繂鈻撻崹顔界仌濡炪値鍋勯ˇ鐢稿Υ閸愨晝绡€闁搞儜鍛毇闂備礁澹婇崑鍛洪弽顓犲祦闁靛繆鈧尙绠氶梺闈涚墕鐎氼垶宕楀畝鈧槐鎺斺偓锝庝簻椤忣厽鎱ㄦ繝鍐┿仢鐎规洦鍋婂畷鐔碱敇婢跺牆鐏紒缁樼〒閹风姾顦撮柣锝変憾閹藉爼鎮欓悜妯煎幈闂佹枼鏅涢崣鎰板箣閻愭潙寮垮┑鐘诧工鐎氥劍绂嶅鍫熺厵闁告繂瀚ˉ婊兠瑰鍕姢闁宠鍨块幃鈺咁敃椤厼顥氶梻鍌欑窔閳ь剛鍋涢懟顖涙櫠閹绢喗鐓涢悘鐐殿焾婢ф煡鏌熷畡鐗堝櫧缂侇喗鐟ч幑鍕Ω瑜庨弲銊х磽?/1/2/3 = 0闂?90闂?180闂?270闂傚倸鍊风粈浣革耿闁秴纾块柕鍫濇缁犳儳鈹戦悩鎻掓殨缂?
     *
     * <p>闂傚倸鍊搁崐椋庢濮橆剦鐒界憸宥堢亱濠电偛妫欓幐鎼佹倿? 婵犵數濮烽弫鎼佸磿閹寸姴绶ら柦妯侯棦瑜版帒纾奸柣鎰皺閻涖儵姊洪崫鍕枆闁告ɑ妫冨畷鍫曨敆閳ь剟鎷戦悢鍏肩厪濠㈣泛鐗嗛崜濠氭煏婢跺棙娅嗛柣鎾寸懇瀵爼宕奸悢宄板Б濡炪倐鏅╅崜鐔煎箖娴犲鏁嶆繛鎴炵閸掓盯姊虹拠鈥虫灕妞ゎ偄顦甸獮蹇涘川鐎涙﹩妫冨┑鐐村灦鐢帗绂嶆ィ鍐╃厸闁搞儯鍎遍悘鈺呮煟閹烘垹浠涢柕鍥у楠炴帡骞嬪┑鎰棯闂備焦瀵х粙鎾诲窗閹捐埖顫?1 闂傚倸鍊搁崐宄懊归崶顒€违闁逞屽墴閺屾稓鈧綆鍋呭畷宀勬煙椤旂厧妲婚柍璇叉唉缁犳盯骞欓崘褎鍋呴梻?0闂?
     * <p>闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩顐熷亾閿曞倸鐐婃い鎺嗗亾缂佹劖顨婇弻鐔兼焽閿曗偓婢у鏌ｉ幒宥囩煓闁哄矉缍佹慨鈧柣妯哄暱閺嗗牓姊?1闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁稿顑夐悡顐﹀炊閵娧€妲堥梺璇茬箲婵炲﹪寮婚垾鎰佸悑閹肩补鈧尙鏁栫紓浣瑰劤瑜扮偟鍒掑▎鎾宠摕闁炽儲鍓氶崥瀣箹缁厜鍋撻懠顒佹櫦闂?90闂傚倸鍊风粈浣革耿闁秴纾块柕鍫濇缁犳儳鈹戦悩鍙夋悙闁哄鑳堕埀顒€绠嶉崕鍗炍涘Δ鍐╊偨闁绘劕妯婇悢鍡涙偣妤︽寧顏犻柣蹇涗憾閺?{@code getTransformMatrix()} 闂傚倸鍊搁崐鐑芥嚄閸洖鍌ㄧ憸鏃堝Υ閸愨晜鍎熼柕蹇嬪焺濞茬鈹戦悩璇у伐闁绘锕畷鎴﹀Ω閿旇桨绨婚梺瑙勬緲閻栫厧顬婇鈧弻娑欐償閿涘嫅褔鏌＄仦鍓ф创鐎殿喗鎸虫俊鎼佸Χ閸ャ劍娅﹀┑锛勫亼閸婃洜鎹㈠Δ浣典粓闁告縿鍎插畷鍙夌箾閹存瑥鐏╂鐐灲閻擃偊宕堕妸锕€纰嶉梺鍐插槻椤︻垶鍩為幋锕€鐒洪柛鎰╁妼婵煡姊洪崨濠佺繁闁告挻鐩畷婊堝Ω閳哄倵鎷洪梺鍛婄☉閿曘儲寰勯崟顖涚厱閻庯綆浜滈顐ょ磼鏉堚晛浠滈柣锝嗙箞瀹曠喖顢楅崒姘疄闂傚倷绀侀幖顐﹀疮椤愶箑纾归柟闂寸贰閺佷線鏌熼幆褍顣崇痪?
     * 闂傚倷娴囬褍霉閻戣棄鏋侀柛娑橈攻濞呯姵淇婇妶鍛櫡闁逞屽墮閸熸潙鐣烽妸鈺佺骇闁瑰鍋炶ⅲ?180闂?闂傚倸鍊搁崐鐑芥嚄閸洖纾婚柕濞炬櫅绾惧潡鏌＄仦璇插姎闁藉啰鍠栭弻銊╂偄閸濆嫅銏ゆ煟?闂傚倸鍊风粈渚€骞栭位鍥敃閿曗偓閻ょ偓绻濇繝鍌滃闁稿绻濋弻鏇熺節鎼达絽甯ラ梺鍝勬閸楀啿顫忔繝姘＜婵炲棙鍨垫俊浠嬫偡濠婂嫭绶查柛鐔告尦瀵偊宕橀鑺ユ珳闂佹悶鍎烘禍婊冪毈闂傚倷鐒︾€笛呯矙閹寸姭鍋撳鈧崶褏锛涢梺瑙勫礃椤曆囧箲閼哥偣浜滈柟鎹愭硾娴犳帗绻涘畝濠佺敖缂佽鲸鎸婚幏鍛槹鎼粹€愁瀴闂備礁婀遍…鍫ュ疮閸ф鍋╃€瑰嫰鍋婂鈺呮偣妤︽寧顏犳い鎾跺帶椤啴濡堕崱妯锋嫽闂佸搫鎷嬮崑濠傤嚕?闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒閸ㄥ倻鎲搁悧鍫濆潑闁逞屽墾缁犳垿鎮鹃敓鐘崇劷闁挎梹鍎虫慨娲⒒娴ｈ櫣甯涙い銊ユ嚇閹嗙疀濞戞鍘洪梺鍝勫€哥花閬嶅绩娴犲鐓熸俊顖濇硶缁ㄥ潡鏌涜箛鎾剁劯闁哄矉缍侀幃銏ゅ川婵犲倻顣查梺鎹愬吹閸嬨倝寮婚悢灏佹灁闁割煈鍠楅悘鍫ユ倵濞戞瑧绠炴慨?闂?
     *
     * <p>闂傚倸鍊搁崐鐑芥嚄閸撲礁鍨濇い鏍ㄧ矊閸ㄦ繄鈧箍鍎遍幏瀣偄閸℃ü绻嗘い鏍ㄧ矊閻ㄦ垿鏌ら悧鍫濐嚋闁靛洤瀚粻娑㈠箻鐠轰警鏉搁梻浣侯焾妤犲摜绮旇ぐ鎺戣摕婵炴垯鍨归崡鎶芥煏婵炲灝鍔欑紒銊ヮ煼濮婅櫣鎷犻崣澶婃敪閻庤娲滈弫濠氬春閳ь剚銇勯幒鎴濇灓婵炲吋鍔欓弻鐔碱敊閼测晛鐓熼悗瑙勬礃濞茬喖鐛幘璇茬妞ゎ厽甯炵粔顔筋殽閻愬澧柟宄版噽缁瑩宕归钘夌毃闂傚倷鑳堕、濠冪珶閸儱绠垫い蹇撴缁躲倖绻涘顔荤盎闁绘帒鐏氶妵鍕箳瀹ュ洨鐡橀梺鍏兼緲濞硷繝寮婚悢纰辨晬婵﹩鍓氬▓濠氭倵鐟欏嫭绀堥柛鐘崇墪閻ｅ嘲顭ㄩ崟顒€顎撻梺鎯х箳閹虫捇鎮?*闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敃鈧悿顔姐亜閹拌泛鐦滈柡浣稿閺屾盯顢曢敐鍥┛閻熸粎澧楃敮鎺楃嵁閵忥紕绠鹃柟瀵稿剱閻掍粙鏌ｉ幘鏉戠仴妞ゎ亜鍟存俊鍫曞川椤栨粠鍞堕梻浣烘嚀閸熻法鎹㈤幒鏂垮灊濠电姵鑹剧粻鎶芥煙鐎涙ɑ鈷愭い顐㈢Ч濮婃椽宕烽鈩冾€楅梺鎼炲妿婢ф绮嬪澶嬪€锋い鎺戝€婚鏇㈡⒑閻熼偊鍤熼柛瀣仱楠炲棝宕熼鈧悷閭︾叆闁告洦鍘鹃悾闈涱渻閵堝骸骞栨繛宸幖铻為柛鎰╁妷濡插牓鏌熼悜妯诲鞍闁?*闂?
     * <ul>
     *   <li>{@code getTransformMatrix()} 闂傚倸鍊峰ù鍥х暦閸偅鍙忛柣銏㈩焾缁€澶嬩繆閵堝懏鍣圭紒鎰殜閺岋繝宕堕妷銉т痪闂?OES 闂?2D 闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊绀侀崵顒勬煕閹捐泛鏋涙鐐插暣婵偓闁靛牆鎳愰崝锕€顪冮妶鍡楃瑨闁稿﹨顕ц灋妞ゆ牗绋忔禍婊堟煙閹屽殶闁宠棄顦湁婵犲﹤鐗忛悾鐑樻叏婵犲啯銇濈€规洦鍋婂畷鐔碱敃椤愶紕纾绘繝鐢靛У椤旀牠宕板Δ鍛闁规儼妫勭粻姘舵煕閹伴潧鏋熼柛瀣姉缁辨挻鎷呴懖鈩冨灥閳诲秹寮介鐔叉嫼闂佸憡鎸昏ぐ鍐╃濠靛牏纾奸悹鍥ㄥ絻閺嗭絿鈧?HAL 缂傚倸鍊搁崐鎼佸磹閹间礁纾归柣鎴ｅГ閸婂潡鏌ㄩ弴鐐测偓褰掑磻閿涘嫭鍠愮€广儱顦悡婵嬫煙閹规劦鍤欑紒鐙呯秮閺岋絽螣閸濆嫭姣愰梺鍝勬嚀濞呮洜鎹㈠☉娆愮秶闁告挆鍕还婵＄偑鍊ら崢濂告偋閹捐锛?闂傚倸鍊搁崐鎼佸磹閹间礁纾归柣銏㈩焾绾惧鏌熼幆褜鍤熺紒鈾€鍋撳┑鐘垫暩婵挳宕愰幖浣告辈婵炲棙鎸婚悡鏇㈡煙閸撗冧缓闁稿鍨介弻锛勪沪鐠囨彃顬堥梺瀹犳椤︻垶锝炲鍫濆耿婵妫岄崑鎾诲幢濞嗘垹锛?/li>
     *   <li>{@code texQuarterTurns} 婵犵數濮甸鏍窗濡ゅ啯鏆滄俊銈呭暟閻瑩鏌熼悜妯镐粶闁逞屽墾缁犳挸鐣锋總绋课ㄦい鏃囧Г濞?0 = 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犱即鏌涘┑鍕姢闁活厽鎹囬弻鐔虹磼閵忕姵鐏堥梺姹囧€ら崳锝夊蓟瀹ュ牜妾ㄩ梺鍛婃尵閸犳牕顕ｇ拠娴嬫婵☆垶鏀遍悗濠氭⒑閻熸壆鎽犵紒顔藉▕婵偓闁绘﹩鍋呴弬鈧俊鐐€栧褰掑磿閾忣偆顩烽柨鏂垮⒔绾惧ジ鏌涚仦鍓р槈缂佹う鍥ㄧ厵鐎瑰嫰鍋婇崕蹇涙煟閿濆洤鍘寸€规洖鐖奸崺鐐侯敆婢跺﹤绫嶅┑顔硷攻濡炶棄鐣烽锕€绀嬫い鎰剁稻椤斿嫭淇婇悙顏勨偓鏍垂閻㈠憡鍋嬮柛鈩冪⊕缁犳帡姊绘担铏广€婇柛鎾寸箘缁瑩骞掑Δ鈧悿鐐亜閹烘垵顏柛濠傜埣閺岋綁骞囬鍌欑驳濠电偛鎳忓ú鐔煎蓟閿熺姴骞㈡俊顖氭惈閹界敻姊洪崫鍕拱缂佸鐗滅划璇测槈濮橈絽浜鹃柨婵嗙凹缁ㄧ粯銇勯鈧Λ娆戞崲濞戙垺鏅查柛娑卞枟閹瑩姊洪幐搴㈢８闁稿骸纾崚鎺斺偓锝庡枛缁犺櫕淇婇妶鍕槮婵炲牄鍎靛娲濞戞艾顣哄銈忓瘜閸ㄨ泛鐣烽姀鐘瀻闁瑰濮烽敍婵嬫⒑缁嬫寧婀伴柣鐔村姂瀹曟鐣濋崟顒傚幈闂佹寧绻傜换鎰般€呴浣风箚?/li>
     *   <li>闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画濡炪倖鐗楃粙鎾汇€呴崣澶岀瘈闂傚牊绋掗敍鏃堟煠閺夎法浠㈤柕鍡樺笒椤繈鏁愰崨顒€顥氶梺璇叉唉椤煤濠婂牆绀傛俊顖濐唺缁诲棝鏌熼梻瀵割槮閸烆垶鎮峰鍐€楁い顓炴健瀵€燁槷闁衡偓娴犲鐓熼柟閭﹀墰閹界姷绱撳鍡楃仸闁靛洤瀚伴獮瀣攽閸績鍙洪梻浣筋嚃閸垶鎮為敃鈧銉╁礋椤栨氨鐤€濡炪倖宸婚崑鎾垛偓娈垮枤閸忔﹢寮婚悢鍏煎殞闁绘鐗嗗☉褏绱撻崒姘毙＄紒鑸佃壘閻ｅ嘲螖閸涱厾鍊為梺鍐叉惈閸熶即鏁嶅┑鍥╃閺夊牆澧介崚浼存煙绾板崬浜扮€殿喗鎮傚顕€宕掑鍜冪床婵＄偑鍊栧Λ渚€顢氳閻ｇ敻宕卞☉娆戝幍濡炪倖鐗楅懝楣冨汲閿濆洠鍋撶憴鍕闁哥姵鐗犻妴浣肝旀担鐟邦€撻梺鎯х箺椤锝為幇鐗堚拻闁稿本鐟чˇ锕傛煙鐠囇呯？闁哥姴锕ら鍏煎緞婵犲倻鈧參鎮楃憴鍕婵炲眰鍔庣划濠氬棘濞嗗墽鍞甸柣鐘叉惈閹碱偊藝椤掑嫭鐓曢悗锝庡亝鐏忎即鏌熷畡鐗堝殗鐎规洘锕㈤幃娆擃敆閸屾簽銉モ攽閻樻鏆滅紒杈ㄦ礋瀹曟垵鈽夐姀鐘碉紮闂佺鍕垫當闁哄鑳堕埀顒€绠嶉崕鍗灻洪敐鍛煢妞ゅ繐鐗婇悡娆愩亜閺嵮勵棞闁哄牜鍓熼幃妤咁敃閿旇В鎷绘繛杈剧秬椤濡甸悢鍝ョ闁绘挸瀛╅崑銉р偓瑙勬礃缁诲棛绮诲☉銏犲嵆闁绘柨鍢茬花銉╂煟鎼达紕鐣柛搴″船鐓ら柨鏇炲€哥壕缁樻叏濡炶浜鹃梺璇″枟閿曘垽骞冨▎鎾搭棃婵炴垶顨呴ˉ姘繆閻愵亙绱栧ù锝呮啞閸ｆ娊鏌涚€ｎ偅灏柍缁樻崌瀹曞綊顢欓悾灞肩爱闂傚倷鑳堕…鍫ヮ敄閸℃稑绠查柛銉墮閽冪喐绻涢幋鐐电煂闁汇倐鍋撻梻浣告惈濞层垽宕濈仦鐐弿闁哄洨濮风壕钘壝归敐鍕煓闁告繄鍎ら妵鍕償濠靛棗寮甽ink #setTexQuarterTurns}闂?
     *       闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画閻熸粌閰ｉ獮鍫ュΩ瑜夐崑鎾斥槈濞呰櫕鍨垮畷锝堢疀濞戞瑧鍘介梺褰掑亰閸撴稒绂掑☉銏＄厱閻庯綆鍋撻懓鍧楁煛鐏炵偓绀冪€垫澘瀚板畷鐓庘攽閸℃娼氱紓鍌氬€搁崐鎼佸磹閹间絸鍥偨缁嬭儻鎽曢梺闈涱焾閸庮喖危閸喍绻嗘い鏍ㄦ皑娴犮垺銇勮箛锝呭籍婵﹥妞介幊婵嬪级閸喗鍎梻浣告憸婵敻鎮ч悩缁樺仒妞ゆ棁濮ら崕鐔兼煏韫囧鐏柣锕€鐗撳铏圭矙閹稿孩鎷辩紓渚囧枛缁夋挳鈥﹂崸妤€鍐€鐟滃寮ㄦ禒瀣厽闁归偊鍓涢幗鐘电磽瀹ュ棗鐏﹂柕鍥у楠炲鈹戦崶褎鐣婚梻浣虹《閺備線宕戦幘鎰佹富闁靛牆妫楃粭鎺楁煕婵犲倹鎲搁柡渚囧櫍閹虫粓鎮介悽娈垮晭闂佽瀛╃粙鎺楁晪婵犳鍠栭ˇ鐢稿蓟瀹ュ牜妾ㄩ梺鍛婃尰缁诲牓鏁愰悙鏉戠窞闁归偊鍘奸崜鐟邦渻閵堝棙鐓ュ褏鏅划濠氬籍閸喓鍘卞┑鐐村灦閻燂妇绱為幋鐘电＜闁绘瑦鐟ュú锕傛偂韫囨搩鐔嗛柤鍝ユ暩閵嗘帞鈧厜鍋撴繛鎴欏灪閻?/li>
     * </ul>
     */
    private int texQuarterTurns = 0;
    // No vignette field. Corner darkening was removed entirely: the preview and
    // the recorded file must look the same, and the reference camera does not
    // darken its corners at all (measured corner/centre 106-120%, i.e. above
    // parity). Keeping a field that defaults to 0 would leave a caller able to
    // bring the darkening back, so the whole path is gone.

    /** 闂傚倸鍊峰ù鍥х暦閻㈢绐楅柟鎵閸嬶繝鏌曟径鍫濆壔婵炴垶顭傞弮鍫濈劦妞ゆ帒瀚粻鎺撶節绾版ɑ顫婇柛銊ㄦ硾铻為柛褎顨嗛崐鍨攽閻樺弶澶勯柣鎾存礃缁绘繈妫冨☉娆樻濡炪倕绻戦幐鎶藉蓟濞戙垹围闁搞儜鍕邯闂備礁鎼悮顐﹀礉瀹€鍕叀濠㈣泛谩閻斿吋鍋傞幖鎼枟濠㈡垵鈹戦悩鍨毄闁稿濞€瀹曟垿骞囬弶鎸庣€繝鐢靛У閼瑰墽绮?EGL window surface闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熷▎鈥崇湴閸旀垿宕洪埀顒併亜閹烘垵鈧崵澹曟總绋跨骇闁割偅绋戞俊璺ㄧ磼閻橀潧浠遍柡宀€鍠栭、娆撴嚒閵堝洨鍘┑鐘殿暯閸撴繈骞冮崒娑楃箚闁割偅娲栭悙濠冦亜韫囨挸顏存俊?center-crop 闂傚倸鍊峰ù鍥х暦閸偅鍙忕€规洖娲﹂浠嬫煏閸繃澶勬い顐ｆ礋閺岋繝宕堕妷銉т痪闂佺顑傞弲娑㈠煘閹达附鍋愰悗鍦Т椤ユ繈寮?*/
    private int viewW;
    private int viewH;

    /** 濠电姷鏁告慨鐑藉极閹间礁纾婚柣鎰惈缁犳壆绱掔€ｎ偒鍎ラ柛銈嗘礋閺屾盯顢曢敐鍡欘槰闂佺顑呴崐鍧楀箖濡ゅ懏鏅查幖绮光偓鎰佹骄缂備胶鍋撻崕鎶藉Χ閹间礁钃熼柨婵嗩槸缁秹鏌嶈閸撴瑩鈥旈崘顔奸敜婵°倐鍋撻悷娆欑畵閺屽秷顧侀柛鎾跺枎椤繐煤椤忓嫮顔囬柟鑹版彧缁插搫危閸儲鈷戞繛鑼额嚙婢ь噣鏌曢崼銏╃劸妞ゆ洩缍侀、鏇㈡晝閳ь剙娲块梻浣虹《閸撴繈鎮烽姣椽骞栨担鍦幍闂佸吋绁撮弲鐐舵＂闂備線鈧偛鑻晶顔剧棯缂併垹骞楅悗闈涖偢瀹曞ジ濡烽敂瑙勫缂備胶铏庨崢濂稿箯鐎ｎ喖鍚归柛鎰靛枟閻撴洟鏌ㄥ┑鍡欑缂佸鍠氶埀顒冾潐濞叉ɑ绻涙繝鍥х畺婵犲﹤鐗婇崵宥夋煏婢跺牆鍔氬?60fps 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犱即鏌涘┑鍕姢闁活厽鎹囬弻锝夊閻樺吀绮甸梺鍝勬缁捇寮诲鍫闂佸憡鎸鹃崰鏍嵁?/ GPU 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩顔瑰亾閸愵喖閱囬柣鏃傤焾瀵潡姊虹紒妯虹伇婵☆偄瀚板?闂?*/
    private volatile long frameCount;
    private long inputCount, swapRequests, successfulSwaps;
    private final java.util.concurrent.atomic.AtomicLong lutGeneration = new java.util.concurrent.atomic.AtomicLong();

    private boolean swapChecked() {
        swapRequests++;
        boolean ok = EGL14.eglSwapBuffers(eglDisplay,eglSurface);
        if (ok) successfulSwaps++;
        else SessionStats.trace("egl.swap.failed","encoder",encoderOutput,"code",EGL14.eglGetError());
        if (!ok || swapRequests==1 || swapRequests%90==0) reportSwaps();
        return ok;
    }

    private void reportSwaps() {
        String key = encoderOutput ? "video.gl" : "preview.gl";
        SessionStats.put(key+".inputs",inputCount);
        SessionStats.put(key+".swapRequests",swapRequests);
        SessionStats.put(key+".swaps",successfulSwaps);
        SessionStats.put(key+".presentation","unknown");
    }
    private final long[] durations=new long[90];
    private void measureDraw(long sequence,long elapsed,boolean encoding){
        durations[(int)((sequence-1)%durations.length)]=elapsed;
        if(sequence%durations.length==0){
            java.util.Arrays.sort(durations);
            SessionStats.put(encoding?"video.glP95Ms":"preview.glP95Ms",durations[85]/1e6);
        }
    }
    public final com.miuicam.recorder.engine.StreamTiming inputs=new com.miuicam.recorder.engine.StreamTiming("preview.uniqueInputFps");
    private long renderNanos;
    private long lastStatLog;
    private long lastStatFrames;
    /** 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩顔瑰亾閸愵喖骞㈡俊鐐存礃濡炶棄顕ｆ禒瀣垫晣闁绘劖顔栭崬瀛樼節濞堝灝鏋熼柨鏇楁櫊瀹曟鈻庨幘宕囧姦濡炪倖甯婄粈浣该归閿亾鐟欏嫭绌跨紒鍙夊劤椤曘儵宕熼婵囧媰闂佽姤锚椤︽娊宕濆鈧濠氬磼濞嗘劗銈伴梺绋款儐閸旀牠寮茬捄浣曟棃宕ㄩ鐔蜂壕闁告劦鍠栭獮銏′繆閵堝拑鏀婚悗闈涚焸濮婅櫣绮欓幐搴㈡嫳缂備緡鍠栫粔褰掔嵁閸℃稑唯闁冲搫鍊婚崢鍗炩攽閻愭潙鐏﹂柣鐔村劦钘熼悗锝庡墰绾?33.3ms 婵犵數濮烽。钘壩ｉ崨鏉戠；闁告侗鍙庨悢鍡樹繆椤栨氨姣為柛瀣尭椤繈鎮℃惔銏㈠綆闂備浇顕栭崰姘跺磻閹捐埖宕叉繝闈涙－濞尖晜銇勯幘璺轰粶濠㈢懓瀚板缁樻媴閸涘﹤鏆堝┑鐐额嚋缁犳挸鐣峰鍫熸櫇闁稿本姘ㄩ敍娑㈡偡濠婂嫭顥堢€?闂傚倸鍊搁崐鐑芥嚄閸洖纾婚柕濞炬櫅绾惧潡鏌＄仦璇插姎闁藉啰鍠栭弻銊╂偄閸濆嫅銏ゆ煟?M3 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁嶉崟顒佹闂佹悶鍎洪崜娆戝瑜版帗鐓涚€规搩鍠栭幊蹇撯枔?60fps 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犱即鏌涘┑鍕姢闁活厽鎹囬弻锝夊閻樺吀绮甸梺鍝勬缁捇寮诲鍫闂佸憡鎸鹃崰鏍嵁?闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊鑳堕悡顖炴煕濡も偓閸熷潡鎮鹃悜钘夌閻熶椒鐒﹀浠嬨€侀弮鍫濈妞ゆ挆鍕戙劑姊婚崒娆戭槮闁圭⒈鍋嗛幏鐘绘倷閸濆嫮顦ㄥ銈呯箰濡矂寮搁弽顓熲拺閻犲洦鐓￠妤呮煟韫囨棁澹樻い顓炵仢铻ｉ悘蹇旂墪娴滅偓鎱ㄥΟ绋垮姎濠殿喖鍊块弻娑㈠煘閹傚?*/
    private long slowFrames;

    public PreviewGlPipeline(Context ctx) {
        this.app = ctx.getApplicationContext();
        this.glThread = new HandlerThread("MCAM_GLPreview");
        this.glThread.start();
        this.glHandler = new Handler(glThread.getLooper());
        // Stated once per session so the absence of corner darkening is a logged
        // fact rather than something to be inferred from a measurement.
        Log.i(TAG, "vignette=disabled");
    }

    public void setLutStrength(float s) {
        lutStrength = Math.max(0f, Math.min(1f, s));
    }


    /** 闂傚倸鍊搁崐鐑芥嚄閸洖纾块柣銏㈩焾閻ょ偓绻涢幋娆忕仼缂佺姷鍠栭弻宥夊Ψ閿旂晫浼囬梺琛″亾闁挎洖鍊归悡鍐喐濠婂牆绀堥柣鏃囧亹瀹撲線鏌″搴′簮闁稿鎸搁埥澶娾枍閾忣偄鐏撮柟顕嗙節婵＄柉顦寸痪鍓ф櫕閳ь剙绠嶉崕閬嶅箯鐎ｎ喖纾块煫鍥ㄦ煟娴滄粓鏌￠崶顭嬵亪宕濋敃鍌涚厱闁宠鍎虫禍鐐繆閻愵亜鈧牜鏁繝鍥ㄥ€块柨鏃傛櫕椤╂煡鏌曢崼婵囶棤缂佺娀绠栭弻娑㈠焺閸愮偓鐤侀梺鍛婄懃鐎氫即寮?Surface 闂傚倸鍊风粈渚€骞栭位鍥敍閻愭潙浜辨繝鐢靛Т濞层倗绮绘导瀛樼厵闂傚倸顕ˇ锕傛煕濮樻剚娼愰柕鍥у楠炴﹢宕￠悙鍏告偅闁哄鏅滅换鍐崲濞戙垹绠婚悗娑欘焽濞堛倕顪?闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敂钘変罕濠电姴锕ょ€氼噣銆呴崣澶岀瘈濠电姴鍊搁弸銈嗙箾鐏忔牗娅婇柡灞炬礃缁绘稖顦查柟铏姍閺佸秴顭ㄩ崘鐐瘜闂侀潧鐗嗛幊鎰不娴煎瓨鐓欓柛鎰皺缁犲鎸婂┑鍫熷枑闁哄倹顑欓崵鏇㈡煕椤愶絾绀€闁绘挻鐩弻娑氫沪閸撗佲偓鎺楁煕濞嗗繑顥滈柍?null闂?*/
    public Surface cameraSurface() {
        return cameraSurface;
    }

    /**
     * 闂傚倸鍊峰ù鍥х暦閸偅鍙忕€广儱顦悙濠囨煠閸涘鍟忔俊顐ｇ墬娣囧﹪鎮欓鍕ㄥ亾閺嶎厼绠伴柟闂寸缁犵儤绻濇繝鍌滃闁稿骸顦伴妵鍕疀閹炬惌妫￠梺鍝ュ枑閸ㄥ潡寮婚弴銏犻唶婵犻潧妫岄崑鎾诲川婵犲嫷娲告俊銈忕到閸燁垶鎮￠弴銏″€堕柣鎰版涧娴滈箖鏌ｉ妸锕€鐏╅柣銉邯楠炴垿骞囬顐ｆ崌閺岀喐绗熼崹顔碱瀳闂佸疇顫夐崹鍨暦閻旂⒈鏁冮柕蹇曞閵壯呯＝闁稿本鐟︾粊鏉款渻閺夋垶鍟炵紒鏃傚枛瀹曞崬鈽夊Ο鐓庡Е婵＄偑鍊栫敮鎺楀磹瑜版帒鍚归柍褜鍓熷娲传閸曨厼鈷堥梺鍛婃尵閸犲酣鎮鹃悜鑺ュ仭闂侇叏闄勯崓鐢告煟閻樿櫕銇濈紓鍌涗亢椤ゅ倿姊绘担渚敯闁稿鍔楅幃浼村Ψ閳轰胶顦┑鐘绘涧閻楀繘鎯岄崱娑欑厓鐟滄粓宕滈悢鐓庤摕?{@code onReady}闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁稿顑夐弻娑㈠焺閸愮偓顓洪梺?GL 缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇楀亾闁伙絽鍢茶灒閻炴稈鍓濋悘鍐⒑閸濆嫭鍌ㄩ柛銊ョ秺閹€斥攽閸″繑鏂€闂佺鏈喊宥夊疮閻愮儤鐓涢柛婊€绀佹晶顔姐亜椤撯剝纭堕柟鐟板閹煎綊鎮烽柇锔芥闂?
     *
     * @param output       TextureView 闂?Surface闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熺€涙绠伴柤鏉挎健閺岋綁濡疯閻撶浮aceTexture 闂傚倸鍊搁崐鐑芥倿閿曞倹鍎戠憸鐗堝笒缁€澶屸偓鍏夊亾闁逞屽墴閸┾偓妞ゆ帊鑳堕。鍙夌節閵忊槄鑰块柍?OES 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭罕闂佸搫娲㈤崹鍦不閻樼粯鐓欓柟顖嗗啯顔戞繝銏ｆ硾椤戝洨寮ч埀顒勬⒑閹肩偛鍔橀柛鏂跨Т閳?
     * @param lutAsset     assets 闂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇氶檷娴滃綊鏌涢幇闈涙灍闁稿孩妫冮弻锝夊箻瀹曞洤鍝洪梺?LUT 闂傚倸鍊搁崐鐑芥嚄閸洖绠犻柟鍓х帛閸婅埖鎱ㄥΟ鎸庣【缂佺姳鍗抽弻娑樷攽閸曨偄濮夐梺绋款儐閹瑰洤鐣疯ぐ鎺濇晝妞ゆ帒鍟犻崑鎾舵崉閵娿垹浜?
     */
    /**
     * @param bufferW producer buffer width for the camera SurfaceTexture; pass the
     *                camera's preview output size. Must be &gt; 0 or the preview
     *                will be upscaled from a tiny default buffer.
     * @param bufferH producer buffer height
     */
    public interface Startup { void finished(boolean ready); }
    private volatile boolean stopping;

    public void start(final Surface output, final String lutAsset, final LutEffect effect,
                      final int bufferW, final int bufferH, final Startup onReady) {
        bootBufferW = bufferW;
        bootBufferH = bufferH;
        if (!glHandler.post(() -> {
            boolean success = false;
            try {
                outputSurface = output;
                if (stopping) return;
                if (!initEgl()) {
                    return;
                }
                // 闂傚倸鍊搁崐椋庢濮橆剦鐒界憸宥堢亱濠电偛妫欓幐鍝ョ矆婢舵劖鐓涢柛銉ｅ劚閻忊晠鏌ｉ鐕佹畼闁瑰弶鎮傚顕€宕煎┑濠冩啺闂備線娼ц墝闁哄應鏅犲顐ｇ節閸ャ劌浠╁┑鐐村灦瀹稿宕戦幘璇茬闁告侗鍙庡Λ婊堟⒒閸屾瑨鍏屾い銏狅攻缁傚秹顢楅崟鍨櫌濡炪倐鏅滄晶鐜秂ateContext 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画濡炪倖鐗楃粙鎾汇€呴崣澶岀瘈闂傚牊绋掗悞楣冩煥濠靛棙宸濋柣顓熺懄缁绘盯宕卞Ο鍝勫Б濠电偛鐗婇敃銏狀潖濞差亜宸濆┑鐘插閻ｇ敻鏌ｆ惔銏＄殤闁稿繑锚閻ｇ兘鎮介崨濠備汗缂傚倷鐒﹂敋濞寸媭鍨跺铏圭磼濡搫顫呴梺鍝勬噺缁捇鏁愰悙鏉戠窞鐎光偓閳ь剛澹曟總绋跨骇闁割偅绋戞俊鑺ャ亜閵徛板仜 闂傚倸鍊峰ù鍥х暦閸偅鍙忛柟缁㈠櫘閺佸嫰鏌涘☉娆愮稇闁汇値鍠栭湁闁稿繐鍚嬬紞鎴︽煛鐎ｂ晝绐旈柡灞炬礋瀹曠厧鈹戦崼婵冨彙闂備焦鐪归崐鎰板磻閹剧粯鈷掑ù锝呮啞閸熺偟绱掔€ｎ偄娴柟顕€绠栭、鏃堝醇濠靛牆濮︽俊鐐€栧濠氬磻閹惧墎纾肩紓浣姑粭褔鏌?eglMakeCurrent 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀閽冪喖鏌曟繛鐐珦闁轰礁瀚伴弻娑樷槈濞嗘劗绋囩紓浣哄У閻楁绌辨繝鍥ч柛娑卞枛濞咃絿绱撴担鍝勑為柛搴㈠▕閸┾偓妞ゆ巻鍋撶紒鐘茬Ч瀹曟洟鏌嗗鍛枃闂婎偄娲︾粙鎴犲瑜版帗鐓忛柛顐ｇ箖椤ョ姷绱掗悩鍐插姢妞ゎ叀娉曢幑鍕瑹椤栨艾澹夌紓浣稿⒔閸嬫捇骞冮崒鐐茶摕?
                // 闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敃鈧悿顕€鏌ｅΟ娆惧殭闁汇倗鍋撶换娑㈠箣濞嗗繒浠奸梺绋胯閸斿秶鎹㈠☉銏犵婵炲棗绻掓禒楣冩⒑缁嬪潡顎楃紒澶婄秺瀵鈽夐姀鐘插祮闂侀潧顭堥崕铏濠婂牊鈷戦梺顐ゅ仜閼活垱鏅堕鈧幃妤€鈽夐幒鎾寸彋濡ょ姷鍋涘Λ婵嗩嚕椤曗偓瀹曞爼鍩￠崘鈺傜帆闂傚倷绀侀幖顐﹀疮閻樿纾婚柟鎯у缁?initEgl() 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀閽冪喖鏌曟繛鐐珦闁轰礁瀚伴弻娑樷槈濞嗘劗绋囩紓浣哄У閻楁绌辨繝鍥ч柛娑卞幗濞堝爼姊洪崨濠庢畷鐎光偓閹间礁绠栨俊銈呮噺閺呮煡骞栫€涙绠橀柣鈺侀叄濮?new LutRenderer().init()闂?
                // 缂傚倸鍊搁崐鎼佸磹閹间礁纾归柣鎴ｅГ閸婂潡鏌ㄩ弴鐐测偓鍝ョ不閺夊簱鏀介柣妯虹－椤ｆ煡鏌?glCreateShader 闂傚倸鍊搁崐鐑芥嚄閸洍鈧箓宕奸姀鈥冲簥闂佸壊鍋侀崕杈╃矆婢舵劖鐓欓弶鍫濆⒔閻ｈ京鐥幆褎鍋ラ柟顔筋殔閳藉鈻嶉搹顐㈢仸缂佸倸绉规俊鑸靛緞鐎ｎ剙骞愰梻浣侯焾閺堫剛绮欓幋锔绘晪婵犲﹤鎳愮壕濂告煃瑜滈崜鐔煎春閳?0闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁稿顑夐弻娑㈠焺閸愵亝鍣紓浣插亾濠电姴娲﹂崐鐢告煥濠靛棝顎楅柡瀣〒缁辨帡鍩€椤掑嫬閱囬柍鍨涙櫅娴滅偓顨ラ悙鑼虎闁告梹宀搁幃妤€顫濋悡搴㈢彎闂佽鍠氶崗姗€鐛崶顒夋晞闁兼亽鍎哄鏃堟⒒娴ｅ憡璐￠柛瀣崌瀹曟粌顫濈捄铏癸紵闂佽澹嗘晶妤呮偂濞戙垺鍊甸柨婵嗙凹缁ㄥ鏌￠崱娆忎户缂佽鲸甯″畷鎺戔槈濡偐鎳嗘俊鐐€栭幐鎼佸Χ缁嬭法鏆﹂柛妤冨€?EGL_NO_CONTEXT闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熷▎陇顕уú顓€佸鈧慨鈧柣姗€娼ф慨?
                if (!ensureWindowSurface()) {
                    Log.e(TAG, "makeCurrent failed, GL calls would be invalid");
                    return;
                }
                int[] limit=new int[1];
                GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE,limit,0);
                maxTextureSize=limit[0];
                lutRenderer = new LutRenderer();
                if (!lutRenderer.init(app,lutAsset,LUT_VERT,effect==null?null:effect.cube)) {
                    Log.e(TAG, "LutRenderer init failed");
                    return;
                }
                if (!initOesProgram()) {
                    return;
                }
                if (!initMidFbo()) {
                    return;
                }
                if(effect!=null && effect.cube!=null){
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);
                    GLES20.glViewport(0,0,bufferW,bufferH);
                    lutRenderer.setSourceTexture(midTexture,bufferW,bufferH);
                    lutRenderer.draw(1f,false);
                    if(GLES20.glGetError()!=GLES20.GL_NO_ERROR)return;
                }
                cameraTexture = new SurfaceTexture(oesTexture);
                // 銆怭0 ROOT CAUSE, m9銆慉 fresh SurfaceTexture defaults its producer
                // buffer to 1x1. setSize() only ever ran later, from the camera
                // onOpened callback, so the camera streamed into a tiny buffer and
                // the hardware upscaled it to the view. Downstream GL work cannot
                // recover detail that was never captured.
                //
                // The size must be set BEFORE the camera is given this surface, and
                // it must be the SURFACE size (square-ish view buffer), not the
                // camera output size -- SurfaceTexture.setDefaultBufferSize is the
                // producer buffer, which equals what the consumer (GL) reads.
                if (bootBufferW > 0 && bootBufferH > 0) {
                    cameraTexture.setDefaultBufferSize(bootBufferW, bootBufferH);
                    Log.i(TAG, "cameraTexture buffer init " + bootBufferW + "x" + bootBufferH);
                } else {
                    Log.w(TAG, "cameraTexture buffer size unknown at start();"
                            + " the camera may upscale a tiny buffer");
                }
                cameraTexture.setOnFrameAvailableListener(st -> {
                    if (running) {
                        drawFrame();
                    }
                }, glHandler);
                cameraSurface = new Surface(cameraTexture);
                running = true;
                Log.i(TAG, "pipeline ready (OES -> LUT -> output)");
                SessionStats.put("preview.lut",lutAsset);
                success = !stopping;
            } catch (Throwable t) {
                Log.e(TAG, "start failed", t);
            } finally {
                try {
                    if (!success) { releaseInternal(); glThread.quitSafely(); }
                } finally {
                    onReady.finished(success);
                }
            }
        })) {
            output.release();
            onReady.finished(false);
        }
    }

    public boolean prepareInput(int w,int h){
        java.util.concurrent.FutureTask<Boolean> update=new java.util.concurrent.FutureTask<>(()->{
            if(cameraTexture==null)return false;
            cameraTexture.setDefaultBufferSize(w,h);
            if(w!=width || h!=height){
                width=w;height=h;recreateMidFbo();
            }
            return true;
        });
        if(!glHandler.post(update))return false;
        try{return update.get(1500,java.util.concurrent.TimeUnit.MILLISECONDS);}
        catch(Exception failure){
            update.cancel(false);
            SessionStats.event("预览输入尺寸设置失败",failure);return false;
        }
    }
    public void setSize(final int w, final int h) {
        glHandler.post(() -> {
            if (w == width && h == height) {
                return;
            }
            width = w;
            height = h;
            if (cameraTexture != null) {
                cameraTexture.setDefaultBufferSize(w, h);
            }
            recreateMidFbo();
        });
    }

    /**
     * Set the VIEW size (the GL output surface size, i.e. the TextureView size).
     *
     * <p>This is NOT the camera source size. {@link #setSize} carries the camera
     * source (for the mid FBO); this carries the view (for center-crop).
     */
    public void setViewSize(final int w, final int h) {
        glHandler.post(() -> {
            if (w == viewW && h == viewH) {
                return;
            }
            viewW = w;
            viewH = h;
            Log.i(TAG, "view size " + w + "x" + h);
            // Force the next ensureWindowSurface() to re-query and rebuild if the
            // EGL surface does not already match. Without this the surface keeps
            // whatever size it was born with.
            if (eglSurface != EGL14.EGL_NO_SURFACE && eglDisplay != EGL14.EGL_NO_DISPLAY) {
                int[] sw = new int[1];
                int[] sh = new int[1];
                boolean okW = EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, sw, 0);
                boolean okH = EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, sh, 0);
                if (okW && okH && (Math.abs(sw[0] - w) > 2 || Math.abs(sh[0] - h) > 2)) {
                    Log.w(TAG, "view size changed to " + w + "x" + h + ", surface is "
                            + sw[0] + "x" + sh[0] + " -> recreating window surface");
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE,
                            EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    EGL14.eglDestroySurface(eglDisplay, eglSurface);
                    eglSurface = EGL14.EGL_NO_SURFACE;
                }
            }
        });
    }

    /** Change the crop in output coordinates while keeping the EGL surface fixed. */
    public void setDrawFrame(int left, int top, int right, int bottom) {
        glHandler.post(() -> drawFrame.set(left, top, right, bottom));
    }

    private final android.graphics.Rect drawFrame = new android.graphics.Rect();

    /**
     * Apply a rotation compensation on top of the system transform matrix.
     *
     * <p>quarterTurns: 0/1/2/3 = 0/90/180/270 degrees.
     * Default is 0: trust the system. Only set this if runtime testing proves
     * the system orientation is wrong on a specific device.
     */
    public void setTexQuarterTurns(int q) {
        int v = ((q % 4) + 4) % 4;
        glHandler.post(() -> {
            texQuarterTurns = v;
            Log.i(TAG, "tex rotation = " + (v * 90) + " deg");
        });
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public long frameCount() {
        return frameCount;
    }

    /** 濠电姴鐥夐弶搴撳亾濡や焦鍙忛柣鎴ｆ绾剧粯绻涢幋娆忕仼闁汇値鍣ｉ弻娑⑩€﹂幋婵囩彯闂佺粯甯婄划娆撶嵁閺嶎偄鍨濋柣鐔煎亰閸ゆ帡姊洪崷顓炲妺婵炲弶绮撻幃鍧楀焵椤掑嫭鈷戦柛锔诲幖娴滅偓绻涢崗鑲╂噰闁?GPU 婵犵數濮烽弫鎼佸磻閻愬搫绠板┑鐘崇閸庡秵绻濇繝鍌滃缂佲偓鐎ｎ偁浜滈柡鍥╁仦閸ｆ椽鏌ょ粙璺ㄧШ婵﹦绮幏鍛村川婵犲啫鍓甸梻浣告惈閻楁粓宕滈悢鑲╁祦闁瑰鍋熼悷褰掓煃瑜滈崜鐔风暦濞差亜鐒垫い鎺嶉檷娴滄粓鏌熼崫鍕ら悹鎰缁绘盯宕奸悢鍝ヮ槰婵烇絽娲ら敃顏堝箖濞嗘挸绠甸柟鍝勬娴滈箖鏌涜椤ㄥ懘寮告担琛″亾楠炲灝鍔氭い锔诲灦閺屽宕堕浣哄幗闂佸搫娲﹀銊┧囬敂鐣岀闁割偅绋戦埀顒侇殘濡叉劙骞樼€涙ê顎撻梺鍛婃尭瀵埖鏅ラ梻浣圭湽閸╁嫰宕归崗鑲╊洸闁绘劕寮敐澶婄疀妞ゆ帒顦伴崓鐢告⒑閼测晩鐒鹃柣蹇旇壘閳诲秹寮介鐔封偓鐢告煕韫囨搩妲稿ù婊堢畺濮婃椽鏌呴悙鑼跺濠⒀冾嚟閳ь剚顔栭崳顕€宕戞繝鍐х箚闁割偅娲栭獮銏＄箾閸℃〞鎴︽煥閵堝鈷戠痪顓炴噹娴滃綊鎮跺☉鏍у姦闁糕斁鍋撳銈嗗坊閸嬫挾鐥紒銏犲箺閻庨潧銈稿畷濂稿Ψ閿旇瀚奸梻浣告啞缁诲倻鈧凹鍓氱粋宥夋倷閻戞鍘卞┑鈽嗗灡鐎笛囁夋径鎰闂侇剙绉甸悡娆撴⒒閸屾凹鍤熸い锔肩畵閹嘲鈻庡▎鎴犳殼闂佸搫琚崝鎴濐嚕椤曗偓瀹曞爼鈥﹂幋鐑嗘缂傚倸鍊烽悞锕€顫忚ぐ鎺戠闁规儼妫勭粻鏍归悩宸剾闁轰礁绉归弻娑㈠焺閸愨晝顦銈嗘煥椤︾敻寮?*/
    public double avgFrameMs() {
        long n = frameCount;
        return n > 0 ? (renderNanos / 1e6) / n : 0;
    }

    /**
     * BYPASS switch for the blurry-preview diagnosis.
     *
     * <p>When true the OES frame goes straight to the window surface in a single
     * textured quad -- no mid FBO, no LUT pass. If bypass is sharp and the normal
     * path is blurry, the two-pass pipeline is at fault. If both are blurry, the
     * camera side is.
     */
    private volatile boolean bypassLut;

    public void setBypassLut(boolean b) {
        bypassLut = b;
        Log.i(TAG, "bypassLut = " + b);
    }

    public boolean bypassLut() {
        return bypassLut;
    }

    public void stop() {
        stopping = true;
        glHandler.post(() -> {
            releaseInternal();
            glThread.quitSafely();
        });
    }

    /**
     * 闂傚倸鍊搁崐鐑芥嚄閸撲礁鍨濇い鏍仜閺勩儵鏌涢鐘插姎闁稿被鍔岄埞鎴﹀磼濠婂海鍔搁梺鎼炲妼閸婂潡鎮￠锕€鐐婇柕濞р偓濡插牏绱?LUT闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁稿顑夐弻娑樷槈閸楃偟浠紓浣哄У閺屻劑鈥﹂崸妤佸殝闂傚牊绋戦～宥夋⒑缂佹ɑ灏柛濠傤煼閸┾偓妞ゆ巻鍋撶紒鐘茬Ч瀹曟洟鏌嗗鍛枃闂佸綊鍋婇崰妤咃綖閺囥垺鐓ラ柡鍥╁仜閳ь剙缍婇幃鈥斥槈濡繐缍婇弫鎰板川椤旇棄鏋戦梻浣告贡閺咁偅鎱ㄩ悽鍨床婵炴垶鑹鹃弸鍫ユ煕濡ゅ啫浠уù鐙€鍨崇槐鎾寸瑹閸パ勭亪濡炪値鍘鹃崗妯侯嚕椤愩埄鍚嬪璺猴功椤︽澘顪冮妶鍡楀Ё缂佹彃娼″鎼佸礃椤旇В鎷绘繛鎾村焹閸嬫挻绻涙担鍐插悩濞戙垹妫樻繛鍡欏亾鐎靛矂姊洪崷顓炲妺婵﹨宕电划濠氬棘濞嗗墽鍞甸梺鍏兼倐濞佳勬叏閸モ晝纾奸柍褜鍓氬鍕箛椤撶姴甯惧┑鐘垫暩閸婎垶宕橀…鎴滅磻闂備線娼ч悧濠囨偂閳ユ剚娼栨繛宸簻娴肩娀鏌涢弴銊ュ箹闁愁亪浜堕弻锝堢疀閹惧墎鐤勯梺鍛婃煥妤犵宓勯梺褰掑亰閸擄箑顭囬埡鍛仯閺夌偞澹嗙粔?
     *
     * <p>闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁撻悩鍐蹭画濡炪倖鐗楃粙鎾汇€呴崣澶岀瘈闂傚牊绋掗悘鈺呮煟閻旂顥愭俊鎻掔墦閺屾洝绠涢弴鐐愩儲銇?LUT 缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇炲€哥壕鍧楁煕閹邦垼鍤嬮柤鏉挎健濮婃椽顢楅埀顒傜矓鐎靛摜涓嶉柡宓偓閺€浠嬫煟濡搫绾у璺哄閺岋繝宕担绋库拫闂佽鍠楅敃銏ゅ箖濞嗘挻鍤嬫繛鍫熷椤ュ鏌ｆ惔锝嗘毄濠⒀勵殜楠炴垿宕堕鈧粻鏍ㄤ繆閵堝懏鍣洪柛瀣剁節閺屸剝寰勭€ｎ亶鍤嬮梺璇茬箲濞叉粎妲愰幘瀛樺濞寸姴顑呴幗鐢告⒑瀹曞洦鍤€妞ゃ垹婀?缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇炲€哥壕鍧楁煕閹邦垼鍤嬮柤鏉挎健濮婃椽顢楅埀顒傜矓鐎靛摜涓嶉柡宓偓閺€浠嬫煟濡搫绾ч柟鍏煎姈濞艰鈹戦崶鈺冾啎闁哄鐗嗘晶浠嬪箖婵傚憡鐓涢悘鐐电摂濡偓閻庤娲忛崹浠嬨€佸Δ鍛妞ゆ垼濮ょ€?FBO闂傚倸鍊搁崐椋庢濮橆剦鐒界憸宥堢亱闂佸搫鍟崐鑽ょ不閺冨牊鐓欓柛顭戝亞椤庘偓 缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇炲€哥粈澶愭煛瀹ュ骸骞戦柍褜鍓欓崯鏉戠暦閵娾晜鍤嬫い鎴炲閻繑绻濋悽闈涗沪闁搞劌澧庨崰濠傤吋婢跺﹦锛涘┑顔姐仜閸嬫捇鏌＄仦鐐缂佺粯鐩幃娆擃敆娴ｅ搫绲惧┑鐘殿暯閸撴繈濡靛鍫濈闁硅揪绠戦拑鐔兼煏婵炲灝鍔楁俊鎻掔墛閹便劌螖閳ь剙螞濞嗘垹鎳呴梻鍌氬€风粈渚€骞夐敓鐘冲仭闁靛／鍕簥濠殿喗銇涢崑鎾垛偓娈垮枛椤嘲鐣锋總绋课ㄩ柕澶婄岸閺呯娀寮婚弴鐔风窞婵☆垳鍎ら悘宥吤瑰鍕创婵﹦绮幏鍛村捶椤撶喕寮撮梻浣虹《閺呮稓鈧矮鍗抽獮鍐焺閸愩劎绐為柣蹇曞仧閾忓骸顭?
     * 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁嶉崟顒佹闂佸湱鍎ら崵姘洪鍛珖闂侀€炲苯澧撮柟顕€绠栭幃婊堟寠婢跺孩鎲伴梻渚€娼ч¨鈧紒鐘冲灥閳绘挾浠︾憴锝嗘杸闁圭儤濞婂畷鎰板箻缂佹ê鈧潡鏌ㄩ弴鐐扮椽?&lt;10ms闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏楣冩闁稿孩顨婇弻娑樼暆閳ь剟宕戦幋锕€鐒垫い鎺嗗亾闁稿﹤娼″畷娲晸閻樿尙顦ㄩ梺瀹犳〃閻掞箓鎮楅銏♀拻濞达絿顭堥ˉ蹇涙煕鐎ｎ亝鍣介柛鎺撳笚閹棃濡搁敃鈧禒顓炩攽閻樼粯娑фい鎴濇閸╂盯骞掑Δ浣哄幈闁诲繒鍋犻褔鍩€椤掍焦灏甸柤楦块哺缁轰粙宕ㄦ繝鍕箰闂佽绻掗崑鐘虫叏閵堝绐楁俊顖濄€€閺€?
     *
     * @param lutAsset assets 闂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇氶檷娴滃綊鏌涢幇闈涙灍闁稿孩妫冮弻锝夊箻瀹曞洤鍝洪梺?LUT 闂傚倸鍊搁崐鐑芥嚄閸洖绠犻柟鍓х帛閸婅埖鎱ㄥΟ鎸庣【缂佺姳鍗抽弻娑樷攽閸曨偄濮夐梺绋款儐閹瑰洤鐣疯ぐ鎺濇晝妞ゆ帒鍟犻崑鎾舵崉閵娿垹浜?
     * @param onDone   闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁嶉崟顒佹闂佸湱鍎ら崵姘洪鍛珖闂侀€炲苯澧撮柟顕€绠栭幃婊堟嚍閵夈儲顓绘俊鐐€栭崹鐓幬涢崟顒傤洸濡わ絽鍟悡鐔兼煟閺傛寧鎯堟い锝呭悑缁绘繈鍩€椤掍礁顕遍悗娑欘焽閸橀亶姊洪棃娑辩叚缂佺姵鍨垮畷顐︽惞閸忓浜鹃悷娆忓缁€鈧梺缁樼墪閵堟悂鐛崘銊㈡瀻闁规儳纾ˇ顓熺箾鏉堝墽绉い鏇熺墵瀹曨垶鍩€椤掑嫭鈷掗柛灞剧懅閸斿秹鎮楃粭娑樻噽閻瑩鏌熺€涙绠伴柤鐗堝閹?缂傚倸鍊搁崐鎼佸磹閻戣姤鍊块柨鏇楀亾闁伙絽鍢茶灒閻炴稈鍓濋悘鍐⒑閸濆嫭鍌ㄩ柛銊ョ秺閹€斥攽閸″繑鏂€闂佺鏈喊宥夊疮閻愮儤鐓涢柛婊€绀佹晶顔姐亜椤撶偞鍋ラ柟铏矒閹粙鎮欓崗澶婁壕闁圭儤姊荤壕濂告煃瑜滈崜姘嚗閸曨垰绠涙い鎾跺Т楠炲牊绻濋悽闈涗粶婵☆偅顨堥幑銏ゅ箛閺夎法鍔﹀銈嗗坊閸嬫挾绱撳鍜冨伐妞ゆ洩缍侀獮搴ㄦ嚍閵夈儰绨婚梻浣告啞缁哄潡宕曢鈧鎼佸冀椤撶啿鎷虹紓鍌欑劍閿氶柣蹇ョ畵閹锋垶娼忛埡鍐暥闂佺鎻梽鍕煕閹达附鐓曟繛鎴烇公閸旂喖鏌涢悢鍝ュ弨婵﹤顭峰畷鐔碱敃閵忊晙绱旈柣搴ゎ潐濞叉粓骞婇幘浼欑稏婵犻潧鐗婂畷澶愭煣韫囨凹鍤冩俊?
     */
    public void switchLut(final String lutAsset, final LutEffect effect, final LutSwitchCallback onDone) {
        long ticket = lutGeneration.incrementAndGet();
        if (!glHandler.post(() -> {
            boolean committed = false;
            LutRenderer candidate = new LutRenderer();
            try {
                if (!running || stopping || ticket!=lutGeneration.get() || midTexture==0
                        || !ensureWindowSurface()) return;
                if (!candidate.init(app,lutAsset,LUT_VERT,effect==null?null:effect.cube)) return;
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);
                candidate.setSourceTexture(midTexture,width,height);
                candidate.setTexRotation(texQuarterTurns);
                candidate.draw(1f,false);
                if (!candidate.ready() || GLES20.glGetError()!=GLES20.GL_NO_ERROR
                        || ticket!=lutGeneration.get() || stopping) return;
                LutRenderer prior = lutRenderer;
                lutRenderer = candidate;
                if(effect!=null)setLutStrength(effect.fraction());
                committed = true;
                if (prior!=null) prior.release();
                SessionStats.put("preview.lut",lutAsset);
            } catch (RuntimeException | OutOfMemoryError failure) {
                Log.e(TAG,"LUT switch failed",failure);
            } finally {
                if (!committed) candidate.release();
                if (onDone!=null) onDone.onSwitched(committed,lutAsset);
            }
        }) && onDone!=null) onDone.onSwitched(false,lutAsset);
    }

    public interface LutSwitchCallback {
        void onSwitched(boolean ok, String lutAsset);
    }

    /** 闂傚倸鍊峰ù鍥敋瑜嶉湁闁绘垼妫勭粻鐘绘煙閹规劦鍤欓悗姘槹閵囧嫰骞掗幋婵愪患濠殿喛顫夐悡锟犲蓟閵娿儮鏀介柛鈾€鏅滄晥闂備胶绮幐鎼佸磹閹间礁鐓橀柟杈鹃檮閸嬫劙鏌熺紒妯虹瑲婵炲牊鐓″娲传閸曞灚笑缂傚倸绉撮敃顏勵嚕婵犳艾惟闁靛鍨洪～宥呪攽閳藉棗鐏ョ€规洜鏁哥划锝呪枖閸嶇 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犱即鏌涘☉姗嗙叕婵炲牅绮欓弻娑樷攽閸曨偄濮曞銈庡亝濞茬喖寮婚悢鐓庣闁归偊鍓涢崢顐︽⒑閸濆嫭顥炵紒顔肩Ч楠炲牓濡搁妷銏℃杸闂佺硶鍓濋悷褎瀵奸崶顒佲拺缂備焦蓱閻撱儵鏌熼搹顐㈠闁糕斁鍋撳銈嗗坊閸嬫捇鏌ｈ箛鏃囧妞ゎ厼鐏濊灒閻忓繑鐗曟禍鐐叏濡厧甯跺褍顕埀顒冾潐濞测晝绱炴笟鈧顐﹀箻缂佹ê浜归梺鍛婂姌瀵挾绱撻幘缈犵箚闁绘劦浜滈埀顑惧€濆畷銏ゆ偩鐏炵偓娈伴梺缁樺姉閺佹悂鎯岄崱娑欑厱闁斥晛鍟伴埊鏇㈡煟?*/
    private void releaseInternal() {
        reportSwaps();
        if(overlay!=null){overlay.release();overlay=null;}
        stamp=null;
        running = false;
        try {
            if (cameraSurface != null) {
                cameraSurface.release();
                cameraSurface = null;
            }
            if (cameraTexture != null) {
                cameraTexture.release();
                cameraTexture = null;
            }
            if (lutRenderer != null) {
                lutRenderer.release();
                lutRenderer = null;
            }
            if (midFbo != 0) {
                GLES20.glDeleteFramebuffers(1, new int[]{midFbo}, 0);
                midFbo = 0;
            }
            if (midTexture != 0) {
                GLES20.glDeleteTextures(1, new int[]{midTexture}, 0);
                midTexture = 0;
            }
            if (oesTexture != 0) {
                GLES20.glDeleteTextures(1, new int[]{oesTexture}, 0);
                oesTexture = 0;
            }
            if(toneGpu!=null){toneGpu.release();toneGpu=null;}
            if (midProgram != 0) {
                GLES20.glDeleteProgram(midProgram);
                midProgram = 0;
            }
            if (oesProgram != 0) {
                GLES20.glDeleteProgram(oesProgram);
                oesProgram = 0;
            }
        } catch (Throwable t) {
            Log.w(TAG, "release failed: " + t);
        } finally {
            releaseEgl();
            if (!encoderOutput && outputSurface != null) outputSurface.release();
            outputSurface = null;
        }
    }

    // ------------------------------------------------------------ GL init

    private boolean initEgl() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) {
            Log.e(TAG, "eglInitialize failed");
            return false;
        }
        int[] attr = {
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                encoderOutput ? android.opengl.EGLExt.EGL_RECORDABLE_ANDROID : EGL14.EGL_NONE, 1,
                EGL14.EGL_NONE,
        };
        EGLConfig[] cfgs = new EGLConfig[1];
        int[] n = new int[1];
        if (!EGL14.eglChooseConfig(eglDisplay, attr, 0, cfgs, 0, 1, n, 0) || n[0] == 0) {
            Log.e(TAG, "no window EGL config");
            return false;
        }
        eglContext = EGL14.eglCreateContext(eglDisplay, cfgs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            Log.e(TAG, "eglCreateContext failed");
            return false;
        }
        eglConfig = cfgs[0];
        return true;
    }

    private EGLConfig eglConfig;

    /**
     * Create the EGL window surface if missing, and LOG its real size.
     *
     * <p>History: the original version returned early whenever an eglSurface
     *
     * <pre>
     *   if (eglSurface != EGL_NO_SURFACE) return true;   // never rebuilt
     * </pre>
     *
     * <p>This check is a FALLBACK, not the fix for the m9 blurry preview.
     * Measured on thyme, the EGL surface was 1080x2250 from the first frame
     * and always matched the view, so this branch never fired. The actual
     * cause was the SurfaceTexture producer buffer being sized after
     * new Surface() had already been handed to the camera -- the camera then
     * streamed into a tiny buffer that the compositor upscaled. See
     * docs/06_M9_PREVIEW.md. Kept for other devices and view-size changes.
     */
    private boolean ensureWindowSurface() {
        if (outputSurface == null || !outputSurface.isValid()) {
            return false;
        }
        boolean needNew = (eglSurface == EGL14.EGL_NO_SURFACE);
        if (!needNew) {
            int[] w = new int[1];
            int[] h = new int[1];
            boolean okW = EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, w, 0);
            boolean okH = EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, h, 0);
            int sw = okW ? w[0] : -1;
            int sh = okH ? h[0] : -1;
            int wantW = viewW > 0 ? viewW : sw;
            int wantH = viewH > 0 ? viewH : sh;
            if (sw > 0 && sh > 0 && (Math.abs(sw - wantW) > 2 || Math.abs(sh - wantH) > 2)) {
                Log.w(TAG, "EGL surface " + sw + "x" + sh + " != view " + wantW + "x" + wantH
                        + " -> rebuilding (this is the blurry-preview bug)");
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT);
                EGL14.eglDestroySurface(eglDisplay, eglSurface);
                eglSurface = EGL14.EGL_NO_SURFACE;
                needNew = true;
            }
        }
        if (!needNew) {
            return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext);
        }
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, outputSurface,
                new int[]{EGL14.EGL_NONE}, 0);
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            Log.e(TAG, "eglCreateWindowSurface failed");
            return false;
        }
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            Log.e(TAG, "eglMakeCurrent failed after create");
            return false;
        }
        logSurfaceFacts("created");
        return true;
    }

    /**
     * Print the three sizes that matter for the blurry-preview question.
     *
     * <p>If {@code surface} is much smaller than {@code view}, the renderer is
     * drawing into a small buffer and the compositor is upscaling it -- that is
     * the whole bug in one line of log.
     */
    private void logSurfaceFacts(String when) {
        int sw = -1;
        int sh = -1;
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE) {
            int[] q = new int[1];
            if (EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, q, 0)) {
                sw = q[0];
            }
            if (EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, q, 0)) {
                sh = q[0];
            }
        }
        int[] vp = new int[4];
        try {
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, vp, 0);
        } catch (Throwable ignored) {
        }
        Log.i(TAG, String.format(java.util.Locale.US,
                "surface[%s] egl=%dx%d view=%dx%d viewport=%d,%d %dx%d"
                        + " src=%dx%d midFbo=%dx%d",
                when, sw, sh, viewW, viewH, vp[0], vp[1], vp[2], vp[3],
                width, height, width, height));
    }

    private boolean initOesProgram() {
        SessionStats.put("gpu.vendor",GLES20.glGetString(GLES20.GL_VENDOR));
        SessionStats.put("gpu.renderer",GLES20.glGetString(GLES20.GL_RENDERER));
        SessionStats.put("gpu.version",GLES20.glGetString(GLES20.GL_VERSION));
        SessionStats.put("gpu.egl",EGL14.eglQueryString(eglDisplay,EGL14.EGL_EXTENSIONS));
        int[] limit=new int[1];GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE,limit,0);
        SessionStats.put("gpu.textureLimit",limit[0]);
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        oesTexture = tex[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        int vs = compile(GLES20.GL_VERTEX_SHADER, OES_VERT);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, OES_FRAG);
        if (vs == 0 || fs == 0) {
            return false;
        }
        midProgram = GLES20.glCreateProgram();
        GLES20.glAttachShader(midProgram, vs);
        GLES20.glAttachShader(midProgram, fs);
        GLES20.glLinkProgram(midProgram);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(midProgram, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] != GLES20.GL_TRUE) {
            Log.e(TAG, "OES program link failed: " + GLES20.glGetProgramInfoLog(midProgram));
            return false;
        }
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        oesUSampler = GLES20.glGetUniformLocation(midProgram, "uTexture");
        detailUniform = GLES20.glGetUniformLocation(midProgram, "uDetail");
        texelUniform = GLES20.glGetUniformLocation(midProgram, "uTexel");
        oesUTexMatrix = GLES20.glGetUniformLocation(midProgram, "uTexMatrix");
        oesAPosition = GLES20.glGetAttribLocation(midProgram, "aPosition");
        oesATexCoord = GLES20.glGetAttribLocation(midProgram, "aTexCoord");
        return true;
    }

    private boolean initMidFbo() {
        if (width <= 0 || height <= 0) {
            // 闂傚倸鍊峰ù鍥敋瑜忛幑銏ゅ箛椤旇棄搴婇梺鍦濠㈡绮荤憴鍕╀簻闁规媽娉涢惁婊堟煛娴ｅ壊鍎愰柕鍥у楠炴鎹勯悜妯尖偓鐐箾鐎涙ê娈犻柛濠冪墬缁岃鲸绻濋崶鑸垫櫖濠电娀娼уΛ妤呭箚閻愭祴鏀芥い鏃傘€嬮煬顒傜磼閻樺磭澧垫鐐插暟閹叉挳宕熼鈧鎾绘煟閻斿摜鎳冮悗姘煎墴閹敻顢旈崱娆戯紳婵炶揪绲块…鍫㈢礊娓氣偓閺屾稑螖閳ь剟宕崸妤佸仼鐎瑰嫭瀚堥弮鍫濆窛妞ゆ挶鍨归弫褰掓⒒娓氣偓濞佳呮崲閸儱鍨傚┑鍌滎焾閺?1080p闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熸潏鎯х槣闁轰礁锕弻鐔烘崉閾忕懓绐汼ize 婵犵數濮烽弫鎼佸磻閻愬樊鐒芥繛鍡樻尭鐟欙箓鎮楅敐搴濈敖闁哄棗妫濋弻鐔兼⒒鐎靛壊妲梻鍌氬亞閸ㄥ磭妲愰幒鏂哄亾閿濆骸浜介柛搴涘劦閺?
            width = 1920;
            height = 1080;
        }
        return recreateMidFbo();
    }

    private boolean recreateMidFbo() {
        if (width <= 0 || height <= 0) {
            return true;
        }
        // Mid FBO = ROTATED source dimensions (see the OES pass comment).
        boolean swap = ((sourceRotationDeg % 180) != 0);
        midW = swap ? height : width;
        midH = swap ? width : height;

        if (midFbo != 0) {
            GLES20.glDeleteFramebuffers(1, new int[]{midFbo}, 0);
            midFbo = 0;
        }
        if (midTexture != 0) {
            GLES20.glDeleteTextures(1, new int[]{midTexture}, 0);
            midTexture = 0;
        }
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        midTexture = tex[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, midTexture);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, midW, midH, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE);

        int[] fb = new int[1];
        GLES20.glGenFramebuffers(1, fb, 0);
        midFbo = fb[0];
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, midFbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, midTexture, 0);
        int st = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        if (st != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            Log.e(TAG, "mid FBO incomplete 0x" + Integer.toHexString(st));
            return false;
        }
        Log.i(TAG, "mid FBO " + midW + "x" + midH + " (src " + width + "x" + height
                + " swap=" + swap + ")");
        return true;
    }

    // ------------------------------------------------------------ 濠电姷鏁告慨鐑藉极閹间礁纾婚柣鎰惈缁犳壆绱掔€ｎ偒鍎ラ柛銈嗘礋閺屾盯顢曢敐鍡欘槰闂?

    private void drawFrame() {
        if (!running || cameraTexture == null || lutRenderer == null) {
            return;
        }
        long t0 = System.nanoTime();
        try {
            if (!ensureWindowSurface()) {
                return;
            }
            // Retry a mid-FBO rebuild that was requested while no context was
            // current. Without this the renderer keeps sampling a dead FBO and
            // the preview stays black for the whole session.
            if (midFboDirty) {
                if (recreateMidFbo()) {
                    midFboDirty = false;
                    Log.i(TAG, "deferred mid FBO rebuild done");
                } else {
                    return;
                }
            }
            cameraTexture.updateTexImage();
            inputCount++;
            inputs.frame(cameraTexture.getTimestamp());
            if (android.os.Build.VERSION.SDK_INT >= 33 && frameCount % 30 == 0) {
                try {
                    previewDataSpace = cameraTexture.getDataSpace();
                } catch (RuntimeException unavailable) {
                    previewDataSpace = 0;
                }
            }
            cameraTexture.getTransformMatrix(texMatrix);

            // ---- 1. OES -> mid FBO ----
            //
            // 闂備線娼уΛ娆撳焵? 濠电儑绲藉ù鍌炲窗濞戙埄鏁? m9闂備線娼уΛ娆撳矗閸掔尃 mid FBO is sized to the ROTATED camera frame, not
            // to the view. Drawing a 1080x1920 (portrait) camera frame into a
            // 1920x1080 (landscape) FBO stretches it 2.08x vertically, and no
            // later stage can undo that: the LUT pass resamples an already
            // destroyed image. That is why the preview measured Laplacian ~1.5
            // while the recorded video (which never goes through GL) measured
            // ~475.
            //
            // The mid FBO now matches the rotated source, so this pass is 1:1 and
            // the only remaining resample is the final center-crop to the view.
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, midFbo);
            GLES20.glViewport(0, 0, midW, midH);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

            drawCameraTexture();

            // ---- 2. 婵犵數濮烽弫鎼佸磻閻愬搫鍨傞柛顐ｆ礀缁犲綊鏌嶉崫鍕櫣闁活厽顨婇弻娑㈠箛閳轰礁顥?FBO 闂?LUT 闂?闂傚倸鍊峰ù鍥敋瑜忛幑銏ゅ箳濡も偓绾剧粯绻涢幋鐐殿暡鐎规洘鐓￠弻鐔兼焽閿曗偓閺嬨倕鈽?----
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            // ===== P0 FIX: center-crop fill =====
            // Was unconditional glViewport(0,0,width,height) where width/height
            // were the CAMERA source size (1920x1080) while the window surface was
            // the VIEW size (portrait). A fullscreen quad is always NDC -1..1, so
            // whatever the source aspect was, it got stretched to the view aspect.
            // That is the real cause of the earlier face distortion.
            //
            // Now: compute the rect that COVERS the view while preserving aspect,
            // and hand it to glViewport. glViewport is allowed to exceed the
            // framebuffer; the GPU clips the overflow. That is center-crop:
            // correct aspect + no letterbox bars.
            int[] vp = centerCropViewport();
            // If a draw band is set, restrict the viewport to that band so the
            // visible rectangle can move without resizing the View (which would
            // destroy and recreate the EGL window surface under the camera).
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            if (clipHeight > 0) {
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
                GLES20.glScissor(clipLeft, clipBottom, clipWidth, clipHeight);
            }
            GLES20.glViewport(vp[0], vp[1], vp[2], vp[3]);
            lutRenderer.setSourceTexture(midTexture, width, height);
            lutRenderer.setTexRotation(texQuarterTurns);
            lutRenderer.draw(comparing?0f:lutStrength, exposureAssist);

            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            if (!swapChecked()) return;
            frameCount++;
            long dtFrame = System.nanoTime() - t0;
            renderNanos += dtFrame;
            measureDraw(frameCount,dtFrame,false);
            // 33.3ms = 30fps 婵犵數濮烽。钘壩ｉ崨鏉戠；闁告侗鍙庨悢鍡樹繆椤栨氨姣為柛瀣尭椤繈鎮℃惔銏㈠綆闂備浇顕栭崰姘跺磻閹捐埖宕叉繝闈涙－濞尖晜銇勯幘璺烘瀾闁绘繍鍋呯换婵嬫偨闂堟稐娌梺鎼炲妼婢у酣宕氶幒鎾村劅闁挎稑瀚幊鍐⒒閸屾瑧顦﹂柟纰卞亰钘濇い鎰剁畱閻ょ偓绻涢幋鐐╂（婵炲樊浜滃洿闂佸憡绮堥悞锕傚磽閻㈠憡鈷戦梻鍫熶腹濞戙垹宸濇い鎺戝€婚幉鐟扳攽閻樿尙妫勯柡澶婄氨閸嬫捇骞橀崜浣虹劶婵炶揪缍€濞咃綁宕″鑸电厵缂備降鍨归弸鐔兼煕鐎ｃ劌濡介柕鍥у瀵€燁槼妞ゃ儲绮庣槐鎺撳緞婵犲偆鏆㈢紓渚囧枛閻楁挸鐣? 闂傚倸鍊搁崐椋庣矆娓氣偓楠炲鏁嶉崟顒佹闂佹悶鍎洪崜娆戝瑜版帗鐓涚€规搩鍠栭幊蹇撯枔閸忚偐绠鹃柟鐐綑閻掑綊鏌涚€ｎ偅灏甸柍褜鍓濋～澶娒洪埡鍐濞撴埃鍋撶€殿噮鍋婇獮鍥级閸喚鐛╂俊鐐€栭悧妤冨垝鎼达紕鏆ゅ〒姘ｅ亾婵?
            if (dtFrame > 33_333_333L) {
                slowFrames++;
            }

            long now = System.currentTimeMillis();
            if (now - lastStatLog > 5000) {
                // 闂?闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敂钘変罕濠电姴锕ら悧鍡欑矆閸喓绠鹃柛鈩兠悘锝夋煟閹烘埊鏀婚柕鍥у瀵粙顢曢～顓熷媰闂備焦濞婇弨杈╂暜閿熺姴钃熼柍鈺佸暙缁剁偤鎮楅敐搴濈敖濞寸姴鎲＄换婵嗏枔閸喗鐏堥梻浣稿簻缂嶄礁顕?/ 闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敂钘変罕濠电姴锕ら悧鍡欑矆閸喓绠鹃柛鈩兠悘锝夋煟閹烘埊鏀婚柕鍥у瀵粙顢曢～顓熷媰闂備焦濞婇弨杈╂暜閿熺姴绠栨俊銈傚亾闁宠棄顦埢宥夋惞椤愩垻浼岄柦妯荤箘閹叉悂寮▎鐐稁婵犵數濮甸懝楣冩倿?缂?fps闂?
                // 闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢敃鈧悿顕€鏌ｅΟ娆惧殭闁汇倗鍋撶换娑㈠箣濞嗗繒浠奸梺绋胯閸斿秶鎹㈠☉銏犵婵炲棗绻掓禒楣冩⒑?frameCount*1000/now闂傚倸鍊搁崐鐑芥倿閿旈敮鍋撶粭娑樻噽閻瑩鏌熺€涙绠ラ柣鎺嶇矙閺岋綁顢旈崨顔芥珨 闂傚倸鍊搁崐椋庣矆娓氣偓楠炴牠顢曢妶鍌氫壕婵ê宕崢瀵糕偓瑙勬礈閹虫捇鎮鹃悜钘夌倞鐟滃秹鎮樻繝鍐х箚闁绘劕妯婇崕蹇曠磼閵娿儳鍩ｇ€规洘鍨块獮妯尖偓娑櫭鎾绘⒑閸涘﹤濮夐柛瀣尵缁辩偤宕煎┑鍐╂杸闂佹寧绋戠€氼剚绂掑鍫熺厱濠电姴鍊绘禒銏°亜椤愩垻绠婚柟绛圭節婵″爼宕掑顐㈩棜婵犵數鍋為崹鍫曨敂椤忓牜鏁傞柛顐ゅ枎娴滄姊洪崜鎻掍簴闁稿孩鐓￠幃锟犲Ψ閿斿墽顔曢梺鐟邦嚟閸庢垶绗熷☉娆庣箚闁哄被鍎哄Λ鎴犵磼鏉堛劌娴€规洩绲借灒闁告繂瀚妶顔戒繆閵堝洤啸闁稿顭囧▎銏狀潩閸撲礁绁﹂梺鍦劋椤ㄥ懐鐚惧澶嬬厱閻忕偛澧介埊鏇㈡煕鎼搭喖鐏犻柍?0闂?
                double fps = 0;
                if (lastStatLog > 0) {
                    long dt = now - lastStatLog;
                    long df = frameCount - lastStatFrames;
                    fps = dt > 0 ? (df * 1000.0 / dt) : 0;
                }
                lastStatLog = now;
                lastStatFrames = frameCount;
                if(fps>0)SessionStats.put("preview.glFps",fps);
                SessionStats.put("preview.avgFrameMs",avgFrameMs());
                SessionStats.put("preview.glSize",width+"x"+height);
                Log.i(TAG, String.format(java.util.Locale.US,
                        "frames=%d avg=%.2fms fps=%.1f dropped(>%.0fms)=%d",
                        frameCount, avgFrameMs(), fps,
                        1000.0 / 30.0, slowFrames));
            }
        } catch (Throwable t) {
            SessionStats.event("GL 预览失败",t);
            Log.e(TAG, "drawFrame failed", t);
        }
    }

    private java.nio.FloatBuffer quadBuf;
    private void drawCameraTexture() {
        com.miuicam.recorder.tone.ToneEngine.Frame frame=tone==null?null:tone.frame();
        if(frame!=null && frame.active()){
            try{
                int ds=android.os.Build.VERSION.SDK_INT>=33?cameraTexture.getDataSpace():0;
                int space=(ds>>16)&63, transfer=(ds>>22)&31;
                if(space>4 || transfer>3)throw new IllegalArgumentException("unsupported dataspace "+ds);
                if(toneGpu==null)toneGpu=new com.miuicam.recorder.tone.ToneGpu(app,OES_VERT,OES_FRAG);
                long start=System.nanoTime();
                toneGpu.display(transfer==2 || ds==0x201);
                frame=toneGpu.prepare(tone,encoderOutput,GLES11Ext.GL_TEXTURE_EXTERNAL_OES,oesTexture,width,height,
                        encoderOutput&&lutRenderer==null?0:midFbo,encoderOutput?width:midW,encoderOutput?height:midH);
                if(frame!=null){
                    toneGpu.draw(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,oesTexture,texMatrix,width,height,videoDetail,frame);
                    toneGpu.cost(tone,encoderOutput,start);
                    return;
                }
            }catch(Exception e){
                tone.fail();
                Log.w(TAG,"ATE disabled, continuing native path",e);
            }
        }
        GLES20.glUseProgram(midProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        GLES20.glUniform1i(oesUSampler, 0);
        GLES20.glUniform1i(detailUniform, videoDetail);
        GLES20.glUniform2f(texelUniform, 1f / Math.max(1, width), 1f / Math.max(1, height));
        GLES20.glUniformMatrix4fv(oesUTexMatrix, 1, false, texMatrix, 0);
        bindQuad(oesAPosition, oesATexCoord);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }
    private java.nio.FloatBuffer texBuf;

    private void bindQuad(int aPosition, int aTexCoord) {
        if (quadBuf == null) {
            quadBuf = floatBuffer(new float[]{-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f});
            texBuf = floatBuffer(new float[]{0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f});
        }
        GLES20.glEnableVertexAttribArray(aPosition);
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quadBuf);
        GLES20.glEnableVertexAttribArray(aTexCoord);
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 0, texBuf);
    }

    /**
     * 缂傚倸鍊搁崐鐑芥嚄閼稿灚鍙忛柣銏℃偠閳ь剙鍟村畷銊╁级閹存繃鍎?center-crop 闂?glViewport 闂傚倸鍊烽悞锕€顪冮崸妤€鍌ㄩ柟闂寸閻ょ偓绻涢幋娆忕仾闁搞倕顑呴湁闁稿繐鍚嬬紞鎴炴交?
     *
     * <p>闂傚倸鍊峰ù鍥敋閺嶎厼绀堟慨妯块哺瀹曟煡鏌涢埄鍐姇闁稿孩顨呰灃闁挎繂鎳庨弳鐐烘煛閸滀礁澧柟渚垮妼椤粓宕卞Δ鈧～鈺呮煟閵忊晛鐏涢柛搴ｆ暬瀵鏁愭径妯绘櫆闂佸憡娲熷褔宕滄潏鈺冪＝濞撴艾娲ㄩ崢娑㈡煕閿濆繒绉€殿噮鍋勯鍏煎緞婵犲洤鏁归梻渚€娼ф蹇曟閺囥垹围闁哄被鍎查埛鎴︽煕濠靛棗顏褋鍨介幃妯跨疀鐎ｎ亜顬嬪┑鈥冲级閸旀洟锝炲┑瀣濞达綁鏅叉竟鏇㈡⒒娓氬洤浜濈紒瀣崌閹苯鈻庨幘瀵稿幗濠电姴鐏氶崝鏇㈠几濞戞碍鍋栨繛鍡樻尰閻撴盯鏌涚仦鎹愬闁抽攱妫冮弻锝夋偄閺夋垹浼堥梺璇″枛閸㈡煡鍩㈡惔銈囩杸闁哄啯鍨堕ˉ锝嗙節閻㈤潧浠滈柣掳鍔戦垾锕傚炊椤掆偓閻掑灚銇勯幒鎴濐仱闁稿鎸搁埥澶婎潩鏉堚晛骞嗛梻鍌欒兌缁垳鎹㈠澶婄獥闁哄稁鍓﹂弳浼存⒒娴ｅ憡鎯堥柛鐕佸亜鐓ら柕濞垮劗閺嬫棃姊洪鈧粔鐢告偂?闂?闂?
     * <ul>
     *   <li>婵犵數濮烽弫鍛婃叏瀹ュ绀嬫い鎰╁焺濞兼梹绻濋悽闈涗哗閻忓浚浜滈埢鏃堝即閵忕姷鍔?闂?闂傚倸鍊风粈浣革耿闁秮鈧箓宕奸妷瀣喘閹粙宕ㄦ繝鍌欐埛婵＄偑鍊栧Λ浣规叏閵堝纾块柣鏂垮悑閻撱儵鏌￠崶鈺佷粶闁逞屽墮缂嶅﹪鐛繝鍌楁瀻闁归偊鍠氶惁鍫熺節閻㈤潧浠ч柛瀣崌閿濈偞寰勫畝鈧壕濂稿级閸稑濡跨紒鐘筹耿閺屽秷顧侀柛鎾寸洴閵嗕焦绻濋崑鑺ョ洴瀹曠喖顢樺☉妯瑰闂佽崵鍠愬姗€寮抽柆宥嗙厓闁荤喐婢橀弳锝呪攽椤旂懓浜鹃梻浣虹帛閿氱€殿喖鐖奸幆渚€寮崼鐔叉嫼闂佸湱顭堝ù鐑藉煡婢舵劖鐓涢柛顐亜婢ф挳鏌熺喊鍗炵仸婵﹥妞藉畷銊︾節閸曞灚娈归梻浣规偠閸斿矂濡跺灞撅紓闂備胶纭堕崜婵堢矙閹寸姷涓嶉柛鎰▕閻斿棝鏌ら崫銉︽毄闁靛棙甯楅〃?/li>
     *   <li>婵犵數濮烽弫鍛婃叏瀹ュ绀嬫い鎰╁焺濞兼梹绻濋悽闈涗粶鐎殿喖澧庨埀顒傜懗閸ャ儮鍋?闂?闂傚倸鍊风粈浣革耿闁秮鈧箓宕奸妷瀣喘椤㈡盯鎮滈崱妯绘珦闂備礁鎼崯鐘诲磻閹剧粯鐓欐い鏍ㄧ⊕椤ュ牓鏌℃担绋挎殻鐎规洘甯掗埥澶娾枎韫囨梻鏆繝鐢靛Х閺佸憡鎱ㄧ壕瀣杺婵犵鍓濊ぐ鍐偓姘煎枛鍗遍柟閭﹀厴閺€浠嬫煕閵夈劌鐓愰柣锝堫嚙閳规垿鍩ラ崱妤冧哗闂佸湱鈷堥崑濠囥€佸▎鎰瘈闁告劦浜為惁鍫ユ偡濠婂喚鍎旂€规洜顢婇妵鎰板箳閹存繃鍎俊鐐€栭幐鍫曞垂濞差亜鐤炬い鎺戝€甸崑鎾诲礂婢跺﹣澹曢梻渚€鈧偛鑻晶瀵糕偓娈垮櫘閸ｏ綁寮婚崱妤婂悑闁告盯婢忛弴銏♀拺缁绢厼鎳忚ぐ褏绱撳鍛棞妞ゎ偄绻樺畷绋课旀担鍝勫箥闂備礁鎲＄换鍌溾偓姘槻鍗遍柛顐ｆ礃閻?/li>
     * </ul>
     * 闂傚倷绀侀幖顐λ囬锕€鐤炬繝濠傜墕閽冪喖鏌曟繛鍨壄婵炲樊浜滈崘鈧銈嗘尵閸犲酣宕滈銏♀拺闁告稑锕ユ径鍕煕濮椻偓缁犳牕鐣烽敐澶婄疀妞ゆ棁妫勯弸鎴︽⒑閻撳骸顥忛柛鎾寸懇閹﹢鍩￠崘鈺佹瀾闂佸搫顦悘婵堢棯瑜忕槐鎺楀磼濞戞ɑ璇炴繝纰夌磿閸忔ɑ淇婇幖浣测偓鏍敊閸濆嫮浼堥梺鍝勬湰閻╊垶鐛€ｎ亖鏀介柛銉ｅ妼閸撶敻姊绘担渚敯闁糕晜鐗曢～婵嬪Ω瑜庨～鏇㈡煙閹规劦鍤欑紒鐘差煼閺屾盯骞囬鈧痪褎鎱ㄩ敐鍡楀婵﹥妞介獮鎰償閿濆倹顫嶉梻浣规た閸樻椽鎳楅崜浣稿灊闁哄啫鐗嗙粻缁樸亜閺冨洤浜规い锔规櫅閳规垿鎮欓崣澶嗘灆婵炲瓨绮嶇划鎾崇暦濠靛唯闁冲搫鍊婚崢?GPU 濠电姷鏁搁崑鐐差焽濞嗘挸瑙﹂悗锝庡亞閳瑰秵绻涘顔荤盎闁告俺顫夌换婵囩節閸屾粌顣虹紓浣插亾濠㈣埖鍔栭悡蹇撯攽閻樺弶鎹ｉ柛妯荤⊕閹便劍绻濋崒娑樹淮闂佸搫鏈惄顖炵嵁濞嗘挸绀冪憸蹇涘汲濡ゅ懏鈷?
     *
     * <p>婵犵數濮烽弫鎼佸磻濞戔懞鍥敇閵忕姷顦悗骞垮劚椤︻垳绮堥崼婢濆綊鎮℃惔锝嗘喖闂佸搫鎷嬮崜姘跺箞閵娿儙鐔兼惞閻у摜绀婄紓鍌欒兌婵绱炴繝鍌ゆ綎婵炲樊浜滅粻鐢告煙閻戞ɑ鈷掑ù鐓庢喘濮婄儤娼导瀛橆€栭梺绋匡攻缁诲牓鐛崱娑樼妞ゆ棁鍋愰ˇ鏉款渻閵堝棗绗傜紒?View 闂傚倸鍊烽悞锕傛儑瑜版帒绀夌€光偓閳ь剟鍩€椤掍礁鍤柛鎾跺枎閻ｇ兘寮撮悜鍡樺兊闁哄鐗滈悡鍫濐焽閻斿吋鈷戠紓浣光棨椤忓嫷鍤曢悹杞扮秿閿濆鐒垫い鎺戝閻撶喖骞栨潏鍓хɑ闁哄棭鍓氱换娑㈡嚌閺夊灝鎯炲┑鈥冲级閸旀洟鈥栨繝鍤剁兘宕刊鏀弅 #viewW}/{@link #viewH}闂傚倸鍊烽悞锔锯偓绗涘懐鐭欓柟娆″眰鍔戦崺鈧い鎺戝€荤壕?
     * 濠电姷鏁搁崑鐐哄垂閸洖绠伴柛婵勫劤閻捇姊婚崼鐔峰幏闁挎繂顦粻鐟懊归敐鍥ㄥ殌闁告搩鍣ｅ娲川婵犲嫧妲堥梺鎸庢磸閸庢娊鎳為崡鐑嗘僵妞ゆ挾濮烽惁鍫ユ偡濠婂啴鍙勭€规洘绻堝鎾閻樻彃鎸ら梻浣侯焾閺堫剚绔熼弴銏犵；闁规崘顕ч崹鍌涖亜閹板墎鍒板ù鐘櫊濮婃椽鏌呴悙鑼跺闁告ɑ鎮傞弻鈩冩媴閻戞ê鈧?闂傚倷绀侀幖顐λ囬鐐村亱濠电姴娲ょ粻浼存煙闂傚顦﹂柛?Surface 闂?buffer 闂傚倷娴囬褏鎹㈤幇顔藉床闁圭増婢樼粻瑙勩亜閹拌泛鐦滈柡浣割儐閵囧嫰骞樼捄鐩掞絿鈧娲栭ˇ鐢稿蓟閿濆妫橀柛顭戝枟閸婎垰顪?View闂?
     * 闂傚倸鍊风粈浣革耿闁秲鈧倹绂掔€ｎ亞锛涢梺瑙勫礃缁夘喛銇愰幒鎾充汗濡炪倖姊婚崢褎鎱ㄩ妶鍜佹富闁靛牆楠告禍婊勩亜閹存繍妲搁柣锝囧厴閺佹劖寰勭€ｎ偅鐝抽梻浣告啞娓氭宕板杈╃煓闁告洦鍨遍埛鎴︽煕濠靛棗顏€涙繂鈹戦悙鑼勾闁告梹鍨垮濠氬醇閳垛晛浜鹃柣銏犳啞濞呮粓鏌ｉ幒鎴含鐎殿喖鐖煎畷鐓庘槈濡警鐎寸紓?View 闂傚倸鍊烽懗鍫曪綖鐎ｎ喖绀嬫い鎰╁焺濞兼棃姊绘担铏瑰笡闁绘鍘惧濠囧锤濡も偓缁€宀勬煛瀹ュ海浠㈢憸鏂跨暦閸洘鏅查柛娑卞墮椤?
     *
     * @return {@code [x, y, w, h]}
     */
    private int clipLeft, clipWidth, clipHeight, clipBottom;

    private int[] centerCropViewport() {
        // Query the REAL EGL window surface size. Do not trust viewW/viewH:
        // the layout listener can fire before the GL pipeline exists, and the
        // Surface buffer size is what glViewport actually operates on.
        // Symptom of getting this wrong: viewport reported 1920x1080 while the
        // surface was 1080x2160, so the image filled only the bottom half.
        int vw = 0;
        int vh = 0;
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglSurface != EGL14.EGL_NO_SURFACE) {
            int[] q = new int[1];
            if (EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, q, 0)) {
                vw = q[0];
            }
            if (EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, q, 0)) {
                vh = q[0];
            }
        }
        if (vw <= 0 || vh <= 0) {
            vw = viewW > 0 ? viewW : width;
            vh = viewH > 0 ? viewH : height;
        }
        if (width <= 0 || height <= 0 || vw <= 0 || vh <= 0) {
            return new int[]{0, 0, Math.max(1, vw), Math.max(1, vh)};
        }

        // Whether the SOURCE is presented rotated 90/270. This must come from the
        // sensor/display relationship, NOT from texQuarterTurns (which is only a
        // compensation layered on top of the system transform).
        //
        // Getting this wrong wrecks the crop: a landscape 1920x1080 source that is
        // displayed as portrait 1080x1920 was still treated as 1.78 aspect, so the
        // viewport came out 4000x2250 and 73% of the frame got clipped.
        boolean swap = ((sourceRotationDeg % 180) != 0);
        float srcW = swap ? height : width;
        float srcH = swap ? width : height;
        clipLeft = clipHeight = clipBottom = 0;
        clipWidth = vw;
        if (!drawFrame.isEmpty()) {
            int left = Math.max(0, Math.min(drawFrame.left, vw - 1));
            int top = Math.max(0, Math.min(drawFrame.top, vh - 1));
            int right = Math.max(left + 1, Math.min(vw, drawFrame.right));
            int bottom = Math.max(top + 1, Math.min(vh, drawFrame.bottom));
            clipLeft = left;
            clipWidth = right - left;
            clipHeight = bottom - top;
            clipBottom = vh - bottom;
            vw = clipWidth;
            vh = clipHeight;
        }
        float viewAspect = vw / (float) vh;
        float srcAspect = srcW / Math.max(1f, srcH);

        int drawW;
        int drawH;
        if (srcAspect > viewAspect) {
            // Source is wider: match height, overflow horizontally.
            drawH = vh;
            drawW = Math.round(vh * srcAspect);
        } else {
            // Source is taller: match width, overflow vertically.
            drawW = vw;
            drawH = Math.round(vw / srcAspect);
        }
        // 闂傚倷娴囬褏鎹㈤幒妤€纾绘繛鎴欏灩缁犵姷鈧箍鍎遍ˇ浼村吹閸儲鐓欓弶鍫ョ畺濡绢噣鏌￠崪浣稿闁逛究鍔岃灒闁惧繒娅㈢槐鐐差渻閵堝繒绱伴柛妤佸▕瀵鈽夊锝呬壕闁挎繂绨肩花鐣岀磼閻樼儤鐝紒鍌氱Т閳藉濮€閳ュ厖鍖栧┑鐐舵彧缁茶棄顕ｇ捄琛℃瀺闁告稑鐡ㄩ悡鏇㈡煟閹邦剚鈻曢柛銈囧枛閺屽秷顧侀柛鎾寸懃閿曘垽鏌嗗鍐ｅ亾娴ｅ湱绡€闁告洦鍘鹃悡瀣⒑閸︻叀妾搁柛鐘崇墱缁?View闂傚倸鍊烽悞锔锯偓绗涘懐鐭欓柟瀵稿仧闂勫嫰鏌￠崘銊モ偓褰掑磻閺嶎厼绾ч柛顐ｇ☉婵″潡鏌ｉ悢閿嬭础闁硅尙顭堥鍏煎緞濡粯娅旀俊鐐€栭弻銊︽櫠娴犲鍎楅柟鍓х帛閻撴瑧鈧懓瀚竟鍡涙倿閻愵剚鍙忓┑鐘插€归崑銉╂煛?
        int x = clipLeft + (vw - drawW) / 2;
        int y = clipBottom + (vh - drawH) / 2;

        if (!cropLogged || cropLoggedW != drawW || cropLoggedH != drawH) {
            cropLogged = true;
            cropLoggedW = drawW;
            cropLoggedH = drawH;
            Log.i(TAG, String.format(java.util.Locale.US,
                    "crop: view=%dx%d src=%dx%d(swap=%b) draw=%dx%d at (%d,%d)"
                            + " cover=%.1f%%",
                    vw, vh, (int) srcW, (int) srcH, swap, drawW, drawH, x, y,
                    100.0 * drawH / Math.max(1, vh)));
        }
        return new int[]{x, y, drawW, drawH};
    }

    /**
     * Source rotation in degrees: how much the camera frame is rotated before it
     * reaches the view. Set by the caller from
     * (SENSOR_ORIENTATION - displayRotation + 360) % 360.
     */
    private volatile int sourceRotationDeg;

    /** Set the source rotation; rebuilds the mid FBO because its size depends on it. */
    public void setSourceRotationDeg(int deg) {
        int v = ((deg % 360) + 360) % 360;
        glHandler.post(() -> {
            if (v == sourceRotationDeg) {
                return;
            }
            sourceRotationDeg = v;
            Log.i(TAG, "source rotation = " + v + " deg -> recreating mid FBO");
            // The mid FBO is sized to the ROTATED frame, so a rotation change
            // invalidates it. Missing this call was why the FBO stayed 1920x1080
            // (landscape) while the camera produced 1080x1920 (portrait).
            //
            // This MUST run with the EGL context current. When it did not, every
            // GL call here was a no-op against no context: glGenFramebuffers
            // returned 0, glCheckFramebufferStatus reported 0x0, and because the
            // failure was only logged the renderer kept using a dead FBO and
            // output pure black for the rest of the session.
            if (!makeCurrentIfPossible()) {
                midFboDirty = true;
                Log.w(TAG, "mid FBO rebuild deferred: EGL context not current");
                return;
            }
            recreateMidFbo();
        });
    }

    /**
     * Make the EGL context current on this thread, if a surface exists.
     *
     * @return true when GL calls on this thread are valid
     */
    private boolean makeCurrentIfPossible() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE
                || eglContext == EGL14.EGL_NO_CONTEXT) {
            return false;
        }
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext);
    }

    /**
     * Set when the mid FBO could not be rebuilt because no context was current.
     * The render loop retries before drawing, so the picture recovers on the next
     * frame instead of staying black.
     */
    private volatile boolean midFboDirty;

    private boolean cropLogged;
    private int cropLoggedW;
    private int cropLoggedH;
    private static java.nio.FloatBuffer floatBuffer(float[] arr) {
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocateDirect(arr.length * 4);
        bb.order(java.nio.ByteOrder.nativeOrder());
        java.nio.FloatBuffer fb = bb.asFloatBuffer();
        fb.put(arr);
        fb.position(0);
        return fb;
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] != GLES20.GL_TRUE) {
            Log.e(TAG, "shader compile failed: " + GLES20.glGetShaderInfoLog(s));
            GLES20.glDeleteShader(s);
            return 0;
        }
        return s;
    }

    private void releaseEgl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT);
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface);
                eglSurface = EGL14.EGL_NO_SURFACE;
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext);
                eglContext = EGL14.EGL_NO_CONTEXT;
            }
            EGL14.eglTerminate(eglDisplay);
            eglDisplay = EGL14.EGL_NO_DISPLAY;
        }
    }
}
