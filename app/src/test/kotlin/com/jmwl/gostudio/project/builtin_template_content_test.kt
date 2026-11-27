package com.jmwl.gostudio.project

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 内置模板生成内容与改造前逐字一致的回归测试(fixture 直接取自原 create_go_project 的输出) */
class builtin_template_content_test {

    @get:Rule
    val tmp = TemporaryFolder()

    private val TEMPLATE_HELLO_MAIN =
"""
package main

import "fmt"

func main() {
	fmt.Println("Hello from demo!")
}

""".trim() + "\n"

    private val TEMPLATE_HELLO_MOD =
"""
module demo

go 1.21
""".trim() + "\n"

    private val TEMPLATE_CLI_MAIN =
"""
package main

import (
	"fmt"
	"os"
)

func main() {
	if len(os.Args) < 2 {
		fmt.Println("Usage: demo <name>")
		return
	}
	fmt.Printf("Hello, %s! from demo\n", os.Args[1])
}

""".trim() + "\n"

    private val TEMPLATE_CLI_MOD =
"""
module demo

go 1.21
""".trim() + "\n"

    private val TEMPLATE_DATABASE_MAIN =
"""
package main

import (
	"database/sql"
	"fmt"
	_ "modernc.org/sqlite"
)

func main() {
	db, err := sql.Open("sqlite", "./demo.db")
	if err != nil {
		fmt.Println("打开数据库失败:", err)
		return
	}
	defer db.Close()

	_, err = db.Exec(`
		CREATE TABLE IF NOT EXISTS users (
			id INTEGER PRIMARY KEY AUTOINCREMENT,
			name TEXT NOT NULL,
			age INTEGER NOT NULL
		)
	`)
	if err != nil {
		fmt.Println("建表失败:", err)
		return
	}

	result, err := db.Exec("INSERT INTO users (name, age) VALUES (?, ?)", "Alice", 20)
	if err != nil {
		fmt.Println("插入失败:", err)
		return
	}
	id, _ := result.LastInsertId()
	fmt.Println("新建用户 ID:", id)

	rows, err := db.Query("SELECT id, name, age FROM users")
	if err != nil {
		fmt.Println("查询失败:", err)
		return
	}
	defer rows.Close()

	for rows.Next() {
		var user struct {
			ID   int64
			Name string
			Age  int64
		}
		if err := rows.Scan(&user.ID, &user.Name, &user.Age); err != nil {
			fmt.Println("读取失败:", err)
			return
		}
		fmt.Printf("%d %s %d\n", user.ID, user.Name, user.Age)
	}
}

""".trim() + "\n"

    private val TEMPLATE_DATABASE_MOD =
"""
module demo

go 1.21

require (
	modernc.org/sqlite v1.33.1
)
""".trim() + "\n"

    private val TEMPLATE_GIN_MAIN =
"""
package main

import (
	"fmt"
	"net/http"

	"github.com/gin-gonic/gin"
)

type createUserRequest struct {
	Name string `json:"name" binding:"required"`
	Age  int    `json:"age" binding:"gte=0"`
}

func main() {
	r := gin.Default()

	r.GET("/", func(c *gin.Context) {
		c.JSON(http.StatusOK, gin.H{
			"message": "Hello from demo!",
		})
	})

	r.GET("/users/:id", func(c *gin.Context) {
		c.JSON(http.StatusOK, gin.H{
			"id": c.Param("id"),
		})
	})

	r.POST("/users", func(c *gin.Context) {
		var req createUserRequest
		if err := c.ShouldBindJSON(&req); err != nil {
			c.JSON(http.StatusBadRequest, gin.H{"error": err.Error()})
			return
		}
		c.JSON(http.StatusCreated, req)
	})

	fmt.Println("Gin server starting on :8080...")
	if err := r.Run(":8080"); err != nil {
		fmt.Println("启动失败:", err)
	}
}

""".trim() + "\n"

    private val TEMPLATE_GIN_MOD =
"""
module demo

go 1.21

require (
	github.com/gin-gonic/gin v1.10.0
)
""".trim() + "\n"

    private val TEMPLATE_GORM_MAIN =
"""
package main

import (
	"fmt"

	"github.com/glebarez/sqlite"
	"gorm.io/gorm"
)

type User struct {
	ID   uint   `gorm:"primaryKey"`
	Name string `gorm:"size:64;not null"`
	Age  int
}

func main() {
	db, err := gorm.Open(sqlite.Open("demo.db"), &gorm.Config{})
	if err != nil {
		fmt.Println("连接数据库失败:", err)
		return
	}

	if err := db.AutoMigrate(&User{}); err != nil {
		fmt.Println("迁移失败:", err)
		return
	}

	user := User{Name: "Alice", Age: 20}
	if err := db.Create(&user).Error; err != nil {
		fmt.Println("创建失败:", err)
		return
	}

	if err := db.Model(&user).Updates(map[string]any{"age": 21}).Error; err != nil {
		fmt.Println("更新失败:", err)
		return
	}

	var users []User
	if err := db.Limit(10).Find(&users).Error; err != nil {
		fmt.Println("查询失败:", err)
		return
	}

	for _, item := range users {
		fmt.Printf("%d %s %d\n", item.ID, item.Name, item.Age)
	}
}

""".trim() + "\n"

    private val TEMPLATE_GORM_MOD =
"""
module demo

go 1.21

require (
	github.com/glebarez/sqlite v1.11.0
	gorm.io/gorm v1.25.12
)
""".trim() + "\n"

    private val TEMPLATE_APP_UI_MAIN =
"""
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

""".trim() + "\n"

    private val TEMPLATE_APP_UI_MOD =
"""
module demo

go 1.21

require gostudio/appsdk v0.0.0

replace gostudio/appsdk => ./gostudio
""".trim() + "\n"


    @Test
    fun `hello_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "hello")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_HELLO_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_HELLO_MOD)
    }
    @Test
    fun `cli_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "cli")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_CLI_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_CLI_MOD)
    }
    @Test
    fun `database_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "database")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_DATABASE_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_DATABASE_MOD)
    }
    @Test
    fun `gin_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "gin")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_GIN_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_GIN_MOD)
    }
    @Test
    fun `gorm_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "gorm")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_GORM_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_GORM_MOD)
    }

    @Test
    fun `app_ui_layout_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_app_ui_layout_files(dir, "demo")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_APP_UI_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_APP_UI_MOD)
        assertThat(File(dir, "layout.xml").isFile).isTrue()
        assertThat(File(dir, "floats/note.xml").isFile).isTrue()
    }
}
