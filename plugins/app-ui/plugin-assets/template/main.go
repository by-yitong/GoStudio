package main

import "gostudio/appsdk"

func main() {
	app := appsdk.Start()
	tv := app.Text("tv")

	app.Button("btn").OnClick(func() {
		name, _ := app.Text("input").GetText()
		if name == "" {
			name = "GoStudio"
		}
		tv.SetText("你好，" + name + "！")
	})

	app.Run()
}
