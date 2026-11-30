package appsdk

// 这里是设计器后来补上的几种组件：卡片、标签片、输入框容器、分隔线、工具栏、悬浮按钮、侧滑抽屉。
// 它们都能用 Widget 的通用方法（OnClick、SetVisibility、SetAlpha、SetBackground 这些）；
// 另有专门方法的写在各自类型上。

// CardView 圆角卡片容器。
type CardView struct{ FrameLayout }

// ChipGroup 一排标签片的容器，singleSelection="true" 时只能选中一个。
type ChipGroup struct{ Widget }

// TextInputLayout 输入框容器：里面放一个 EditText，标签会浮动到底框上。
type TextInputLayout struct{ Widget }

// MaterialDivider 分隔线。
type MaterialDivider struct{ Widget }

// Toolbar 工具栏（标题栏），title 属性是标题。
type Toolbar struct{ Widget }

// FloatingActionButton 悬浮按钮。
type FloatingActionButton struct{ ImageView }

// DrawerLayout 侧滑抽屉容器；开关抽屉用 app.OpenDrawer() / app.CloseDrawer()。
type DrawerLayout struct{ FrameLayout }

func (a *App) CardView(id string) *CardView {
	return &CardView{FrameLayout{Widget{a, id}}}
}
func (a *App) ChipGroup(id string) *ChipGroup             { return &ChipGroup{Widget{a, id}} }
func (a *App) TextInputLayout(id string) *TextInputLayout { return &TextInputLayout{Widget{a, id}} }
func (a *App) MaterialDivider(id string) *MaterialDivider { return &MaterialDivider{Widget{a, id}} }
func (a *App) Toolbar(id string) *Toolbar                 { return &Toolbar{Widget{a, id}} }
func (a *App) FloatingActionButton(id string) *FloatingActionButton {
	return &FloatingActionButton{ImageView{Widget{a, id}}}
}
func (a *App) DrawerLayout(id string) *DrawerLayout { return &DrawerLayout{FrameLayout{Widget{a, id}}} }

// SetTitle 设置工具栏标题。
func (v *Toolbar) SetTitle(title string) error { return v.setProperty("text", title) }

// GetTitle 读取工具栏标题。
func (v *Toolbar) GetTitle() (string, error) { return v.getProperty("text") }

// SetHint 设置输入框容器上的标签。
func (v *TextInputLayout) SetHint(hint string) error { return v.setProperty("hint", hint) }

// GetHint 读取输入框容器上的标签。
func (v *TextInputLayout) GetHint() (string, error) { return v.getProperty("hint") }
