package com.gostudio.appui.designer

import com.gostudio.appui.runtime_background_color
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.gostudio.appui.designer_colors
import com.gostudio.appui.runtime.runtime_layout_loader
import com.jmwl.gostudio.pluginapi.UiScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class example_request(val tag: String)

internal class example_result(val xml: String)

internal class component_example(
    val tag: String,
    val summary: String,
    val xml: String,
    val points: List<String>,
    val attributes: List<String>
)

private fun example(
    tag: String,
    summary: String,
    xml: String,
    points: List<String>,
    attributes: List<String>
) = component_example(tag, summary, xml.trimIndent(), points, attributes)

private val EXAMPLES: List<component_example> = listOf(
    example(
        "TextView", "显示一段文字。文字、字号、颜色、对齐都在「内容」和「外观」里改；文字太长时可以用省略号或限制行数。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <TextView id="tv_title" text="标题文字" textSize="22sp" textStyle="bold" textColor="#1E88E5"/>
            <TextView id="tv_body" text="正文：可以写很长，超过一行宽度会自动换行。" textColor="#444444" lineHeight="22dp" layout_marginTop="8dp"/>
            <TextView id="tv_ellipsis" text="这一行故意写得特别长，超出宽度时末尾显示省略号" singleLine="true" ellipsize="end" textColor="#888888" layout_marginTop="8dp"/>
        </LinearLayout>
        """,
        listOf("字号用 sp、间距用 dp", "singleLine + ellipsize 做单行省略", "autoLink 让网址、电话可以点"),
        listOf("text", "textSize", "textColor", "textStyle", "gravity", "maxLines", "ellipsize")
    ),
    example(
        "EditText", "输入框。hint 是没输入时的提示，inputType 决定键盘类型（数字、密码、多行等）；读内容用事件里的文本变化或提交。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <EditText id="et_name" hint="请输入姓名" layout_width="match_parent"/>
            <EditText id="et_phone" hint="手机号" inputType="phone" layout_width="match_parent" layout_marginTop="8dp"/>
            <EditText id="et_pwd" hint="密码" inputType="textPassword" layout_width="match_parent" layout_marginTop="8dp"/>
            <EditText id="et_note" hint="多行输入，至少三行高" lines="3" gravity="top" layout_width="match_parent" layout_marginTop="8dp"/>
        </LinearLayout>
        """,
        listOf("宽度一般设成「填满」", "lines 固定行数，minLines 是最少行数", "inputType 选「密码」时输入不回显"),
        listOf("hint", "inputType", "text", "lines", "gravity")
    ),
    example(
        "AutoCompleteTextView", "带自动补全的输入框。候选内容要由代码提供（Go 侧设置适配器），输入达到 threshold 个字后弹出候选。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <AutoCompleteTextView id="act_city" hint="输入城市名，会弹出候选" threshold="1" layout_width="match_parent"/>
        </LinearLayout>
        """,
        listOf("候选列表由代码填", "threshold 是触发补全的最少字数"),
        listOf("hint", "threshold", "inputType")
    ),
    example(
        "Button", "按钮。设好 id 后，在「事件」里点「点击事件」就会生成 on_<id>_click；enabled 设为否是置灰的不可用状态。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <Button id="btn_submit" text="提 交" layout_width="match_parent"/>
            <Button id="btn_plain" text="描边按钮" background="#FFFFFF" strokeColor="#00ACC1" strokeWidth="1dp" layout_width="match_parent" layout_marginTop="8dp"/>
            <Button id="btn_disabled" text="不可用状态" enabled="false" layout_width="match_parent" layout_marginTop="8dp"/>
        </LinearLayout>
        """,
        listOf("background 改底色，cornerRadius 改圆角", "点击事件：on_按钮id_click", "icon 属性可以给文字配一个图标"),
        listOf("text", "background", "cornerRadius", "enabled", "icon")
    ),
    example(
        "ImageView", "显示图片。src 填项目里的图片路径（属性里点「选图」会拷进 images 目录）；scaleType 决定缩放方式。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <ImageView id="iv_cover" layout_width="match_parent" layout_height="180dp" background="#C8CACD" scaleType="centerCrop" cornerRadius="12dp"/>
            <ImageView id="iv_avatar" layout_width="64dp" layout_height="64dp" background="#8A8A8A" scaleType="centerCrop" cornerRadius="32dp" layout_marginTop="12dp"/>
        </LinearLayout>
        """,
        listOf("示例里没有图片，用底色占位", "圆形头像：cornerRadius 设为宽的一半", "centerCrop 裁剪填满，fitCenter 完整显示"),
        listOf("src", "scaleType", "cornerRadius", "adjustViewBounds")
    ),
    example(
        "ImageButton", "只有图标没有文字的按钮。图标同样用 src 指定；常用在返回、关闭、加号这类位置。",
        """
        <LinearLayout orientation="horizontal" padding="16dp">
            <ImageButton id="ib_back" background="#00ACC1" layout_width="48dp" layout_height="48dp" cornerRadius="24dp"/>
            <ImageButton id="ib_more" background="#E0E0E0" layout_width="48dp" layout_height="48dp" cornerRadius="8dp" layout_marginLeft="12dp"/>
        </LinearLayout>
        """,
        listOf("点击事件和 Button 一样", "固定 48dp 方便手指点"),
        listOf("src", "background", "cornerRadius")
    ),
    example(
        "CheckBox", "复选框，可以多选。checked 是初始勾选状态；代码里用 set_checked / is_checked 读写。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <CheckBox id="cb_agree" text="我已阅读并同意协议" checked="true"/>
            <CheckBox id="cb_news" text="接收消息通知" layout_marginTop="4dp"/>
        </LinearLayout>
        """,
        listOf("各自独立，互不影响", "buttonTint 改对勾颜色"),
        listOf("text", "checked", "buttonTint")
    ),
    example(
        "RadioButton", "单选框，要放进「单选组」里才会互斥。同一组里选一个，其余自动取消。",
        """
        <RadioGroup id="rg_size" orientation="vertical" padding="16dp">
            <RadioButton id="rb_s" text="小杯"/>
            <RadioButton id="rb_m" text="中杯" checked="true"/>
            <RadioButton id="rb_l" text="大杯"/>
        </RadioGroup>
        """,
        listOf("外层用 RadioGroup 包住", "用 is_checked 判断选了哪个"),
        listOf("text", "checked", "buttonTint")
    ),
    example(
        "Switch", "开关。checked 是初始打开状态，常用于设置的开关项。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <Switch id="sw_wifi" text="Wi-Fi" checked="true" layout_width="match_parent"/>
            <Switch id="sw_bt" text="蓝牙" showText="true" layout_width="match_parent" layout_marginTop="4dp"/>
        </LinearLayout>
        """,
        listOf("thumbTint 滑块颜色，trackTint 轨道颜色", "showText 在滑块里显示开/关"),
        listOf("text", "checked", "showText", "thumbTint", "trackTint")
    ),
    example(
        "ToggleButton", "按下会保持住的按钮，用 textOn / textOff 分别写打开、关闭时的文字。",
        """
        <LinearLayout orientation="horizontal" padding="16dp">
            <ToggleButton id="tb_bold" textOn="已加粗" textOff="加粗" checked="true"/>
            <ToggleButton id="tb_italic" textOn="已斜体" textOff="斜体" layout_marginLeft="8dp"/>
        </LinearLayout>
        """,
        listOf("和开关类似，但更像按钮", "checked 控制初始状态"),
        listOf("textOn", "textOff", "checked", "background")
    ),
    example(
        "Chip", "标签片，像标签、筛选条件这种小胶囊。可以勾选、可以带关闭按钮，通常放在「标签组」里。",
        """
        <ChipGroup id="cg_tags" padding="16dp">
            <Chip id="chip_choice" text="可勾选" checkable="true"/>
            <Chip id="chip_checked" text="已选中" checkable="true" checked="true" chipBackgroundColor="#C8E6F9"/>
            <Chip id="chip_close" text="可关闭" closeIconVisible="true"/>
        </ChipGroup>
        """,
        listOf("chipBackgroundColor 改底色", "放在 ChipGroup 里会自动横向排开、自动换行"),
        listOf("text", "checkable", "checked", "closeIconVisible", "chipBackgroundColor")
    ),
    example(
        "ProgressBar", "进度条。默认是圆圈；style 设为 horizontal 是横条，配 max / progress 使用。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <ProgressBar id="pb_ring" layout_gravity="center_horizontal"/>
            <TextView text="下载中 60%" textSize="13sp" layout_marginTop="16dp"/>
            <ProgressBar id="pb_line" style="horizontal" layout_width="match_parent" max="100" progress="60" trackThickness="8dp" trackCornerRadius="4dp" layout_marginTop="4dp"/>
            <ProgressBar id="pb_busy" style="horizontal" layout_width="match_parent" indeterminate="true" layout_marginTop="8dp"/>
        </LinearLayout>
        """,
        listOf("代码里用 set_progress 改进度", "indeterminate 是来回滚动的「处理中」", "indicatorColor 圆圈颜色，trackColor 横条底色"),
        listOf("style", "max", "progress", "indeterminate", "trackThickness", "indicatorColor")
    ),
    example(
        "SeekBar", "可拖动的滑条。max 是最大值，progress 是当前位置；拖动时触发进度变化事件。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <TextView text="音量" textSize="14sp"/>
            <SeekBar id="sb_volume" layout_width="match_parent" max="100" progress="35" layout_marginTop="4dp"/>
        </LinearLayout>
        """,
        listOf("宽度设成「填满」", "thumbTint 滑块颜色，progressTint 已走过部分的颜色"),
        listOf("max", "min", "progress", "thumbTint", "progressTint")
    ),
    example(
        "RatingBar", "评分用的星星。numStars 是星星数，rating 是当前分，stepSize 是每次加几分。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <RatingBar id="rb_score" numStars="5" rating="4" stepSize="1" layout_gravity="center_horizontal"/>
            <RatingBar id="rb_readonly" numStars="5" rating="3.5" stepSize="0.5" isIndicator="true" layout_gravity="center_horizontal" layout_marginTop="8dp"/>
        </LinearLayout>
        """,
        listOf("isIndicator 为真时只展示、不能改", "stepSize 0.5 可以打半颗星"),
        listOf("numStars", "rating", "stepSize", "isIndicator")
    ),
    example(
        "Spinner", "下拉选择框。点开后从列表里选一项；选项要由代码提供（Go 侧设置适配器）。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <TextView text="所在城市" textSize="14sp"/>
            <Spinner id="sp_city" prompt="选择城市" layout_width="match_parent" layout_marginTop="4dp"/>
        </LinearLayout>
        """,
        listOf("选项列表由代码填", "条目选中会触发事件"),
        listOf("prompt", "gravity", "background")
    ),
    example(
        "ListView", "竖向的长列表，一行一项。列表内容由代码提供；行数很多时它会自己复用行，不卡。",
        """
        <ListView id="lv_list" layout_width="match_parent" layout_height="240dp" dividerColor="#E0E0E0" dividerHeight="1dp" background="#FFFFFF"/>
        """,
        listOf("条目内容、点击事件都在代码里接", "dividerHeight 是行与行之间的分隔线"),
        listOf("dividerColor", "dividerHeight", "choiceMode", "fastScrollEnabled")
    ),
    example(
        "GridView", "网格样式的列表，numColumns 是列数，常配合图片墙、九宫格。",
        """
        <GridView id="gv_grid" layout_width="match_parent" layout_height="200dp" numColumns="3" horizontalSpacing="8dp" verticalSpacing="8dp" background="#FFFFFF"/>
        """,
        listOf("条目内容同样由代码提供", "numColumns 设成 2 就是两列"),
        listOf("numColumns", "horizontalSpacing", "verticalSpacing", "stretchMode")
    ),
    example(
        "DatePicker", "日期选择器，用户滚动年月日选一个日期；代码里能读到选中的年月日。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <DatePicker id="dp_date" layout_width="match_parent"/>
        </LinearLayout>
        """,
        listOf("spinnersShown 滚轮样式，calendarViewShown 日历样式", "选中的日期用事件或代码读取"),
        listOf("spinnersShown", "calendarViewShown", "firstDayOfWeek")
    ),
    example(
        "TimePicker", "时间选择器。is24Hour 设为真用 24 小时制。",
        """
        <TimePicker id="tp_time" layout_width="match_parent" is24Hour="true"/>
        """,
        listOf("hour / minute 可以指定初始时间", "is24Hour 决定 12 或 24 小时制"),
        listOf("hour", "minute", "is24Hour")
    ),
    example(
        "CalendarView", "一整个月的日历，可以点选某一天。",
        """
        <CalendarView id="cv_calendar" layout_width="match_parent" layout_height="300dp" background="#FFFFFF"/>
        """,
        listOf("高度给够（300dp 左右）才显示完整", "点某一天会触发日期改变事件"),
        listOf("firstDayOfWeek", "shownWeekCount", "selectedWeekBackgroundColor")
    ),
    example(
        "NumberPicker", "滚轮式的数字选择，在 minValue 和 maxValue 之间滚。",
        """
        <LinearLayout orientation="horizontal" padding="16dp" gravity="center_vertical">
            <NumberPicker id="np_count" minValue="1" maxValue="99" value="3" layout_width="96dp" layout_height="140dp"/>
            <TextView text="件" textSize="16sp" layout_marginLeft="12dp"/>
        </LinearLayout>
        """,
        listOf("wrapSelectorWheel 到头后是否循环", "value 是初始值"),
        listOf("minValue", "maxValue", "value", "wrapSelectorWheel")
    ),
    example(
        "Chronometer", "计时器，从 0 开始往上计时。autoStart 为真时一显示就开始；format 里的 %s 会被替换成时间。",
        """
        <LinearLayout orientation="vertical" padding="16dp" gravity="center_horizontal">
            <Chronometer id="ch_timer" format="已用时 %s" textSize="32sp" textStyle="bold" autoStart="true"/>
            <TextView text="进入页面自动开始计时" textColor="#888888" textSize="12sp" layout_marginTop="4dp"/>
        </LinearLayout>
        """,
        listOf("代码里用 start / stop 控制", "countDown 为真时倒数"),
        listOf("format", "autoStart", "countDown", "textSize")
    ),
    example(
        "TextClock", "自动走动的时钟文字，按格式显示当前时间。",
        """
        <LinearLayout orientation="vertical" padding="16dp" gravity="center_horizontal">
            <TextClock id="tc_time" format24Hour="HH:mm:ss" textSize="40sp" textStyle="bold"/>
            <TextClock id="tc_date" format24Hour="yyyy年MM月dd日 EEEE" textSize="14sp" textColor="#666666" layout_marginTop="4dp"/>
        </LinearLayout>
        """,
        listOf("HH:mm:ss 是时:分:秒，EEEE 是星期", "12 小时制用 format12Hour"),
        listOf("format24Hour", "format12Hour", "timeZone", "textSize")
    ),
    example(
        "VideoView", "播放视频。视频地址由代码设置（本地文件或网址）。",
        """
        <VideoView id="vv_video" layout_width="match_parent" layout_height="200dp" background="#111111"/>
        """,
        listOf("示例里是黑色占位，代码里 set_video_path 后播放", "宽高比 16:9 比较顺眼"),
        listOf("background", "layout_width", "layout_height")
    ),
    example(
        "WebView", "显示网页。url 填网址；网页里的脚本默认允许运行，链接都在组件里打开。",
        """
        <WebView id="wv_page" layout_width="match_parent" layout_height="match_parent" url="https://example.com"/>
        """,
        listOf("预览里只画一个白色占位，运行时是真的网页", "脚本默认允许，不想让网页跑脚本时把 javaScriptEnabled 关掉", "点链接、网页自己跳转都留在组件里，不会跳出去打开浏览器"),
        listOf("url", "javaScriptEnabled")
    ),
    example(
        "FloatingActionButton", "悬浮的圆形按钮，一般放在帧布局的右下角。",
        """
        <FrameLayout layout_width="match_parent" layout_height="220dp" background="#F5F6F8">
            <TextView text="右下角是悬浮按钮" textColor="#666666" layout_gravity="center"/>
            <FloatingActionButton id="fab_add" background="#00ACC1" layout_gravity="right|bottom" layout_margin="16dp" elevation="6dp"/>
        </FrameLayout>
        """,
        listOf("位置由 layout_gravity + 边距决定", "图标用 src 指定；没图标就是个圆片"),
        listOf("src", "background", "layout_gravity", "useCompatPadding")
    ),
    example(
        "MaterialDivider", "一条分隔线，把上下两块内容隔开。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <TextView text="上面的内容" textSize="15sp"/>
            <MaterialDivider dividerColor="#E0E0E0" dividerThickness="1dp" layout_marginTop="12dp"/>
            <TextView text="下面的内容" textSize="15sp" layout_marginTop="12dp"/>
        </LinearLayout>
        """,
        listOf("dividerThickness 改粗细", "dividerInsetStart 让线左边缩进"),
        listOf("dividerColor", "dividerThickness", "dividerInsetStart")
    ),
    example(
        "View", "一块空白的方块，常当色块、横线、占位用。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <View layout_width="match_parent" layout_height="8dp" background="#00ACC1" cornerRadius="4dp"/>
        </LinearLayout>
        """,
        listOf("宽高要自己给", "配 cornerRadius 就是圆角条"),
        listOf("background", "cornerRadius", "layout_width", "layout_height")
    ),
    example(
        "Space", "只占位置、不显示任何东西的空白块，用来把两个组件撑开一点距离。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <TextView text="第一行" textSize="15sp"/>
            <Space layout_width="match_parent" layout_height="24dp"/>
            <TextView text="隔了 24dp 的第二行" textSize="15sp"/>
        </LinearLayout>
        """,
        listOf("也可以直接给下面的组件加「上边距」"),
        listOf("layout_width", "layout_height")
    ),
    example(
        "StatusBarSpacer", "状态栏占位：高度自动等于状态栏的高度。应用默认铺到状态栏后面，把它放在竖向布局的最上面，就能把下面的内容顶到状态栏下面；给它设背景色，颜色会铺满状态栏。",
        """
        <LinearLayout orientation="vertical">
            <StatusBarSpacer background="#1976D2"/>
            <Toolbar title="蓝色工具栏，顶到状态栏下面" background="#1976D2" titleTextColor="#FFFFFF" layout_width="match_parent" layout_height="56dp"/>
            <TextView text="页面内容" layout_margin="16dp"/>
        </LinearLayout>
        """,
        listOf("高度跟着真机走，不用自己填", "想改回「内容不铺到状态栏后面」，也可以给根布局勾上「避开系统栏」", "预览里按这台设备的状态栏高度画"),
        listOf("background", "layout_width", "alpha")
    ),
    example(
        "NavigationBarSpacer", "导航栏占位：高度自动等于底部导航栏的高度。放在最底下，让贴底的内容不被手势条或虚拟按键挡住。",
        """
        <FrameLayout layout_width="match_parent" layout_height="220dp" background="#FAFAFA">
            <TextView text="页面内容" layout_gravity="center" textColor="#666666"/>
            <LinearLayout orientation="vertical" layout_gravity="bottom" layout_width="match_parent">
                <Button id="btn_bottom" text="贴底的按钮" layout_width="match_parent"/>
                <NavigationBarSpacer background="#FFFFFF"/>
            </LinearLayout>
        </FrameLayout>
        """,
        listOf("全屏手势和三键导航的高度不一样，它自己会变", "根布局勾上「避开系统栏」就不需要它"),
        listOf("background", "layout_gravity", "alpha")
    ),
    example(
        "LinearLayout", "线性布局：里面的组件一个接一个排，orientation 决定是竖着排还是横着排。最常用。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <TextView text="登录" textSize="22sp" textStyle="bold"/>
            <EditText id="et_phone" hint="手机号" inputType="phone" layout_width="match_parent" layout_marginTop="12dp"/>
            <EditText id="et_code" hint="验证码" inputType="number" layout_width="match_parent" layout_marginTop="8dp"/>
            <Button id="btn_login" text="登录" layout_width="match_parent" layout_marginTop="16dp"/>
        </LinearLayout>
        """,
        listOf("子组件的 layout_weight 按比例分剩余空间", "gravity 决定子组件整体靠哪边", "showDividers 可以在子组件之间画分隔线"),
        listOf("orientation", "gravity", "layout_weight", "padding", "background")
    ),
    example(
        "FrameLayout", "帧布局：所有组件都叠放在左上角，靠 layout_gravity 和边距摆位置。在设计器里把组件拖进去，放在哪就是哪。",
        """
        <FrameLayout layout_width="match_parent" layout_height="200dp" background="#1E88E5">
            <TextView text="居中的文字" textColor="#FFFFFF" textSize="18sp" layout_gravity="center"/>
            <TextView text="左上角" textColor="#FFFFFF" layout_gravity="left|top" layout_margin="16dp"/>
            <TextView text="右下角" textColor="#FFFFFF" layout_gravity="right|bottom" layout_margin="16dp"/>
        </FrameLayout>
        """,
        listOf("后放的组件盖在先放的上面", "layout_gravity 可以组合，比如 right|bottom"),
        listOf("layout_gravity", "layout_margin", "background", "padding")
    ),
    example(
        "RelativeLayout", "相对布局：子组件相对父布局或相对别的组件定位，适合「标题在左上、按钮在右下」这类排法。",
        """
        <RelativeLayout layout_width="match_parent" layout_height="200dp" padding="16dp" background="#FAFAFA">
            <TextView id="tv_title" text="标题在左上" textSize="18sp" textStyle="bold" layout_alignParentTop="true" layout_alignParentLeft="true"/>
            <TextView text="内容居中" layout_centerInParent="true" textColor="#666666"/>
            <Button id="btn_next" text="右下角的按钮" layout_alignParentRight="true" layout_alignParentBottom="true"/>
        </RelativeLayout>
        """,
        listOf("勾「整体居中」「贴住底部」这类开关就是定位规则", "在设计器里拖动组件时会自动写好这些规则"),
        listOf("layout_centerInParent", "layout_alignParentBottom", "layout_alignParentRight", "gravity")
    ),
    example(
        "GridLayout", "网格布局：按 columnCount 列排，子组件可以用 layout_columnSpan 跨列。",
        """
        <GridLayout columnCount="2" padding="16dp">
            <TextView text="第 1 格" background="#E3F2FD" gravity="center" layout_width="150dp" layout_height="72dp" cornerRadius="8dp"/>
            <TextView text="第 2 格" background="#E8F5E9" gravity="center" layout_width="150dp" layout_height="72dp" cornerRadius="8dp"/>
            <TextView text="跨两列的一格" background="#FFF3E0" gravity="center" layout_width="316dp" layout_height="64dp" layout_columnSpan="2" cornerRadius="8dp" layout_marginTop="8dp"/>
        </GridLayout>
        """,
        listOf("列数由 columnCount 决定", "layout_row / layout_column 指定放在第几行第几列"),
        listOf("columnCount", "rowCount", "layout_columnSpan", "layout_rowSpan", "alignmentMode")
    ),
    example(
        "TableLayout", "表格布局：一行一个「表格行」，行里的组件各占一列。",
        """
        <TableLayout layout_width="match_parent" padding="16dp">
            <TableRow>
                <TextView text="名称" textStyle="bold" padding="8dp"/>
                <TextView text="数量" textStyle="bold" padding="8dp"/>
                <TextView text="单价" textStyle="bold" padding="8dp"/>
            </TableRow>
            <TableRow>
                <TextView text="拿铁" padding="8dp"/>
                <TextView text="2" padding="8dp"/>
                <TextView text="32 元" padding="8dp"/>
            </TableRow>
            <TableRow>
                <TextView text="可颂" padding="8dp"/>
                <TextView text="1" padding="8dp"/>
                <TextView text="12 元" padding="8dp"/>
            </TableRow>
        </TableLayout>
        """,
        listOf("只能放「表格行」，组件再放进行里", "stretchAllColumns 让列平分宽度"),
        listOf("stretchAllColumns", "shrinkAllColumns", "layout_weight")
    ),
    example(
        "TableRow", "表格里的一行，只能放在「表格布局」里。它里面的组件从左到右各占一列。",
        """
        <TableLayout layout_width="match_parent" padding="16dp">
            <TableRow>
                <TextView text="合计" textStyle="bold" padding="8dp"/>
                <TextView text="3 件" padding="8dp" gravity="right"/>
                <TextView text="44 元" padding="8dp" gravity="right"/>
            </TableRow>
        </TableLayout>
        """,
        listOf("gravity 控制这一行的组件整体靠哪边", "列宽由这一列里最宽的那个组件决定"),
        listOf("gravity", "baselineAligned", "layout_weight")
    ),
    example(
        "RadioGroup", "单选组：里面的单选框只能选中一个。",
        """
        <RadioGroup id="rg_pay" orientation="vertical" padding="16dp">
            <RadioButton id="rb_wechat" text="微信支付" checked="true"/>
            <RadioButton id="rb_alipay" text="支付宝"/>
            <RadioButton id="rb_card" text="银行卡"/>
        </RadioGroup>
        """,
        listOf("orientation 为 horizontal 时单选框横着排", "它本质上是线性布局，也能用 gravity"),
        listOf("orientation", "gravity", "layout_weight")
    ),
    example(
        "ScrollView", "竖向滚动容器，内容比屏幕高时可以上下滑。里面只能放一个组件，一般再套一个线性布局。",
        """
        <ScrollView layout_width="match_parent" layout_height="match_parent" background="#FFFFFF">
            <LinearLayout orientation="vertical" padding="16dp" layout_width="match_parent">
                <TextView text="往下翻" textSize="20sp" textStyle="bold"/>
                <TextView text="这里放很长的内容。" textColor="#666666" layout_marginTop="8dp"/>
                <View layout_width="match_parent" layout_height="120dp" background="#E3F2FD" cornerRadius="12dp" layout_marginTop="12dp"/>
                <View layout_width="match_parent" layout_height="120dp" background="#E8F5E9" cornerRadius="12dp" layout_marginTop="8dp"/>
                <View layout_width="match_parent" layout_height="120dp" background="#FFF3E0" cornerRadius="12dp" layout_marginTop="8dp"/>
            </LinearLayout>
        </ScrollView>
        """,
        listOf("高度设成「填满」", "fillViewport 让内容不足一屏时也撑满"),
        listOf("fillViewport", "overScrollMode", "verticalScrollBarEnabled", "background")
    ),
    example(
        "HorizontalScrollView", "横向滚动容器，内容比屏幕宽时左右滑，常做横向的卡片列表。",
        """
        <HorizontalScrollView layout_width="match_parent" padding="16dp">
            <LinearLayout orientation="horizontal" layout_width="match_parent">
                <TextView text="卡片 1" background="#E3F2FD" gravity="center" layout_width="140dp" layout_height="96dp" cornerRadius="12dp"/>
                <TextView text="卡片 2" background="#E8F5E9" gravity="center" layout_width="140dp" layout_height="96dp" cornerRadius="12dp" layout_marginLeft="8dp"/>
                <TextView text="卡片 3" background="#FFF3E0" gravity="center" layout_width="140dp" layout_height="96dp" cornerRadius="12dp" layout_marginLeft="8dp"/>
            </LinearLayout>
        </HorizontalScrollView>
        """,
        listOf("里面的布局 orientation 设为 horizontal", "宽度设成「填满」"),
        listOf("fillViewport", "overScrollMode", "horizontalScrollBarEnabled")
    ),
    example(
        "NestedScrollView", "和滚动视图差不多，但支持嵌套滚动：里面的列表、表格滚到头后会带着外层一起滚。",
        """
        <NestedScrollView layout_width="match_parent" layout_height="match_parent" background="#FFFFFF">
            <LinearLayout orientation="vertical" padding="16dp" layout_width="match_parent">
                <TextView text="嵌套滚动" textSize="20sp" textStyle="bold"/>
                <TextView text="外层是嵌套滚动，里面再放列表时滚动会衔接起来。" textColor="#666666" layout_marginTop="8dp"/>
                <ListView layout_width="match_parent" layout_height="400dp" background="#F5F6F8" cornerRadius="12dp" layout_marginTop="12dp"/>
            </LinearLayout>
        </NestedScrollView>
        """,
        listOf("里面套 ListView / RecyclerView 时用它", "同样只能放一个子组件"),
        listOf("fillViewport", "overScrollMode", "background")
    ),
    example(
        "ViewFlipper", "翻页布局：放几个子组件，一次只显示一个，可以定时自动轮播。",
        """
        <ViewFlipper id="vf_pages" autoStart="true" flipInterval="2000" layout_width="match_parent" layout_height="160dp">
            <TextView text="第 1 页" gravity="center" background="#E3F2FD" textSize="20sp" layout_width="match_parent" layout_height="match_parent"/>
            <TextView text="第 2 页" gravity="center" background="#E8F5E9" textSize="20sp" layout_width="match_parent" layout_height="match_parent"/>
            <TextView text="第 3 页" gravity="center" background="#FFF3E0" textSize="20sp" layout_width="match_parent" layout_height="match_parent"/>
        </ViewFlipper>
        """,
        listOf("flipInterval 是每页停留的毫秒数", "代码里用 show_next / show_previous 手动翻页", "displayChild 指定一开始显示第几页"),
        listOf("autoStart", "flipInterval", "displayChild", "animateFirstView")
    ),
    example(
        "CardView", "卡片：带圆角和投影的容器，里面放什么都可以。常用来做一块一块的内容。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <CardView cornerRadius="12dp" elevation="4dp" background="#FFFFFF">
                <LinearLayout orientation="vertical" padding="16dp">
                    <TextView text="卡片标题" textSize="17sp" textStyle="bold"/>
                    <TextView text="卡片里可以放任意组件，圆角和投影在卡片这一层设。" textColor="#666666" layout_marginTop="6dp"/>
                    <Button id="btn_card" text="卡片里的按钮" layout_marginTop="12dp"/>
                </LinearLayout>
            </CardView>
        </LinearLayout>
        """,
        listOf("刚拖进来时是空的，先有个默认大小；放进第一个组件后改成包住内容", "elevation 控制投影深浅"),
        listOf("cornerRadius", "elevation", "background", "cardMaxElevation")
    ),
    example(
        "ChipGroup", "标签组：把标签片横向排开，放不下自动换行；singleSelection 为真时里面只能选一个。",
        """
        <ChipGroup id="cg_filter" singleSelection="true" selectionRequired="true" chipSpacingHorizontal="8dp" padding="16dp">
            <Chip id="chip_all" text="全部" checkable="true" checked="true"/>
            <Chip id="chip_hot" text="热门" checkable="true"/>
            <Chip id="chip_new" text="最新" checkable="true"/>
            <Chip id="chip_near" text="附近" checkable="true"/>
        </ChipGroup>
        """,
        listOf("只用来装标签片", "chipSpacingHorizontal / Vertical 是标签之间的间距"),
        listOf("singleSelection", "selectionRequired", "chipSpacingHorizontal", "chipSpacingVertical")
    ),
    example(
        "TextInputLayout", "带浮动标签的输入框容器：里面放一个输入框，提示文字、帮助文字、字数统计都在这里设。",
        """
        <LinearLayout orientation="vertical" padding="16dp">
            <TextInputLayout id="til_user" hint="用户名" boxBackgroundMode="outline" helperText="4 到 16 个字母或数字">
                <EditText id="et_user" layout_width="match_parent"/>
            </TextInputLayout>
            <TextInputLayout id="til_pwd" hint="密码" boxBackgroundMode="filled" boxBackgroundColor="#F5F5F5" passwordVisibilityToggleEnabled="true" layout_marginTop="12dp">
                <EditText id="et_pwd" inputType="textPassword" layout_width="match_parent"/>
            </TextInputLayout>
        </LinearLayout>
        """,
        listOf("里面只放一个输入框", "boxBackgroundMode 选「填充」或「描边」两种外观", "counterEnabled + counterMaxLength 显示字数统计"),
        listOf("hint", "boxBackgroundMode", "helperText", "counterEnabled", "passwordVisibilityToggleEnabled")
    ),
    example(
        "Toolbar", "工具栏：显示在顶部的标题栏，左边可以放返回、菜单按钮。",
        """
        <Toolbar id="tb_top" title="首页" subtitle="副标题写在这里" background="#1976D2" titleTextColor="#FFFFFF" subtitleTextColor="#CCE4F7" layout_width="match_parent" layout_height="56dp"/>
        """,
        listOf("高度 56dp 是常规高度", "里面的按钮要由代码添加，或把别的组件放进来"),
        listOf("title", "subtitle", "titleTextColor", "background")
    ),
    example(
        "DrawerLayout", "侧滑抽屉：主内容占满，另一个子组件从屏幕边上滑出来。第一个子组件是主内容，带 layout_gravity 的那个是抽屉。",
        """
        <DrawerLayout layout_width="match_parent" layout_height="match_parent">
            <LinearLayout orientation="vertical" gravity="center" background="#FAFAFA" layout_width="match_parent" layout_height="match_parent">
                <TextView text="主内容区" textSize="18sp"/>
                <TextView text="从屏幕左边向右滑，打开侧边抽屉" textColor="#888888" layout_marginTop="8dp"/>
            </LinearLayout>
            <LinearLayout orientation="vertical" background="#FFFFFF" layout_width="240dp" layout_height="match_parent" layout_gravity="left" elevation="8dp" padding="16dp">
                <TextView text="抽屉菜单" textSize="18sp" textStyle="bold"/>
                <TextView text="菜单项 1" layout_marginTop="16dp"/>
                <TextView text="菜单项 2" layout_marginTop="12dp"/>
            </LinearLayout>
        </DrawerLayout>
        """,
        listOf("抽屉的 layout_gravity 写 left 或 right", "一般当根布局用，宽高填满", "预览里抽屉直接显示在边上，方便编辑"),
        listOf("layout_gravity", "scrimColor", "drawerElevation")
    )
)

private val EXAMPLES_BY_TAG = EXAMPLES.associateBy { it.tag }

internal fun component_example_for(tag: String): component_example? = EXAMPLES_BY_TAG[tag]

internal fun example_pieces_for(sample: d_node, container_tag: String?): List<d_node> {
    val same_direction = container_tag == "LinearLayout" && sample.tag == "LinearLayout" &&
        (sample.attrs["orientation"].isNullOrBlank() || sample.attrs["orientation"] == "vertical")
    return if (same_direction) sample.children.toList() else listOf(sample)
}

internal fun fit_example_piece(piece: d_node, parent: d_node) {
    if ("layout_width" !in piece.attrs && !is_horizontal_container(parent)) piece.attrs["layout_width"] = "match_parent"
}

internal fun example_target_for(selected: d_node?, root: d_node?): d_node? {
    val target = add_target_for(selected).container ?: root ?: return null
    val only_child = target.children.singleOrNull()
    if (target.tag !in SINGLE_CHILD_CONTAINERS || only_child == null) return target
    return if (only_child.is_container) only_child else root?.takeIf { it !== target }
}

@Composable
internal fun example_view(ui_scope: UiScope) {
    val colors = designer_colors()
    val example = (ui_scope.input as? example_request)?.tag?.let(::component_example_for)
    if (example == null) {
        LaunchedEffect(Unit) { ui_scope.close(null) }
        return
    }
    BackHandler { ui_scope.close(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.editor_bg)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val back_interaction = remember { MutableInteractionSource() }
            val back_pressed by back_interaction.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (back_pressed) colors.dialog_icon.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(interactionSource = back_interaction, indication = null) { ui_scope.close(null) },
                contentAlignment = Alignment.Center
            ) {
                Text(text = "‹", fontSize = 24.sp, color = colors.dialog_text, fontWeight = FontWeight.Normal)
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text(text = tag_cn(example.tag), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.dialog_text)
                Text(text = "示例 · 可以直接点下面的控件试试", fontSize = 11.sp, color = colors.dialog_hint)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            example_preview(example.xml)
            example_section("它是什么") {
                Text(text = example.summary, fontSize = 14.sp, lineHeight = 22.sp, color = colors.dialog_text)
            }
            example_section("要点") {
                example.points.forEach { point ->
                    Text(
                        text = "· $point",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = colors.dialog_text,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
            }
            example_section("常改的属性") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    example.attributes.forEach { attr ->
                        Text(
                            text = ATTR_CN[attr] ?: attr,
                            fontSize = 12.sp,
                            color = colors.dialog_icon,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.dialog_icon.copy(alpha = 0.12f))
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
            }
            example_section("布局怎么写") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.editor_bg)
                        .border(1.dp, colors.editor_divider, RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "layout.xml 片段",
                            fontSize = 11.sp,
                            color = colors.dialog_hint,
                            modifier = Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 4.dp)
                        )
                        val clipboard = LocalClipboardManager.current
                        val copy_interaction = remember { MutableInteractionSource() }
                        val copy_pressed by copy_interaction.collectIsPressedAsState()
                        Text(
                            text = "复制",
                            fontSize = 12.sp,
                            color = colors.dialog_icon,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (copy_pressed) colors.dialog_icon.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable(interactionSource = copy_interaction, indication = null) {
                                    clipboard.setText(AnnotatedString(example.xml))
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Text(
                        text = example.xml,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.dialog_text,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Button(onClick = { ui_scope.close(example_result(example.xml)) }, modifier = Modifier.fillMaxWidth()) {
                Text("把示例加到我的布局", fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun example_section(title: String, content: @Composable () -> Unit) {
    val colors = designer_colors()
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.dialog_text)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun example_preview(xml: String) {
    val colors = designer_colors()
    val context = LocalContext.current
    var content by remember(xml) { mutableStateOf<ViewGroup?>(null) }
    var failure by remember(xml) { mutableStateOf<String?>(null) }

    LaunchedEffect(xml) {
        val written = withContext(Dispatchers.IO) {
            runCatching { File.createTempFile("example", ".xml", context.cacheDir).apply { writeText(xml) } }
        }
        val loaded = written.fold(
            onSuccess = { file ->
                runCatching { runtime_layout_loader(context, for_preview = true).load(file).root as? ViewGroup }
                    .also { file.delete() }
            },
            onFailure = { Result.failure<ViewGroup?>(it) }
        )
        loaded.fold(onSuccess = { content = it }, onFailure = { failure = it.message ?: "未知错误" })
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(runtime_background_color())
            .border(1.dp, colors.editor_divider, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        val view = content
        val problem = failure
        when {
            view != null -> AndroidView(
                factory = { FrameLayout(it).apply { clipChildren = true; addView(view) } },
                modifier = Modifier.fillMaxWidth()
            )
            problem != null -> Text(
                text = "示例画不出来：$problem",
                fontSize = 12.sp,
                color = colors.danger,
                modifier = Modifier.padding(24.dp)
            )
            else -> Box(Modifier.fillMaxWidth().height(96.dp))
        }
    }
}
