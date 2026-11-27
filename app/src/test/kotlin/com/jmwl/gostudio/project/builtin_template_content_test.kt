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

    private val TEMPLATE_HTTP_REQUEST_MAIN =
"""
package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
)

type weatherResponse struct {
	City  string    `json:"city"`
	Today weatherDay `json:"1"`
}

type weatherDay struct {
	Date    string `json:"date"`
	Weather string `json:"weather"`
	High    string `json:"high"`
	Low     string `json:"low"`
}

func main() {
	query := url.Values{}
	query.Set("dz", "北京")
	query.Set("return", "json")

	api := "https://api.tangdouz.com/tq.php?" + query.Encode()
	resp, err := http.Get(api)
	if err != nil {
		fmt.Println("请求失败:", err)
		return
	}
	defer resp.Body.Close()

	if resp.StatusCode != http.StatusOK {
		fmt.Println("接口返回状态:", resp.StatusCode)
		return
	}

	body, err := io.ReadAll(resp.Body)
	if err != nil {
		fmt.Println("读取响应失败:", err)
		return
	}

	var weather weatherResponse
	if err := json.Unmarshal(body, &weather); err != nil {
		fmt.Println("解析 JSON 失败:", err)
		return
	}

	fmt.Printf("%s %s：%s，%s ~ %s\n", weather.City, weather.Today.Date, weather.Today.Weather, weather.Today.Low, weather.Today.High)
}
""".trim() + "\n"

    private val TEMPLATE_HTTP_REQUEST_MOD =
"""
module demo

go 1.21
""".trim() + "\n"

    private val TEMPLATE_HTTP_MAIN =
"""
package main

import (
	"fmt"
	"net/http"
)

func main() {
	http.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprintf(w, "Hello from demo!")
	})
	fmt.Println("Server starting on :8080...")
	http.ListenAndServe(":8080", nil)
}
""".trim() + "\n"

    private val TEMPLATE_HTTP_MOD =
"""
module demo

go 1.21
""".trim() + "\n"

    private val TEMPLATE_WEBAPI_MAIN =
"""
package main

import (
	"encoding/json"
	"fmt"
	"net/http"
)

type Response struct {
	Message string `json:"message"`
}

func main() {
	http.HandleFunc("/api", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(Response{Message: "Hello from demo API"})
	})
	fmt.Println("API server on :8080, try /api")
	http.ListenAndServe(":8080", nil)
}
""".trim() + "\n"

    private val TEMPLATE_WEBAPI_MOD =
"""
module demo

go 1.21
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
    fun `http_request_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "http-request")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_HTTP_REQUEST_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_HTTP_REQUEST_MOD)
    }

    @Test
    fun `http_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "http")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_HTTP_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_HTTP_MOD)
    }

    @Test
    fun `webapi_template_files_are_byte_identical`() {
        val dir = tmp.newFolder()
        project_manager.write_go_template_files(dir, "demo", "webapi")
        assertThat(File(dir, "main.go").readText()).isEqualTo(TEMPLATE_WEBAPI_MAIN)
        assertThat(File(dir, "go.mod").readText()).isEqualTo(TEMPLATE_WEBAPI_MOD)
    }

}
