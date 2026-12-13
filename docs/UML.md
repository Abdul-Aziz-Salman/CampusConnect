# CampusConnect: class diagram

Paste the block into https://mermaid.live (or view it on GitHub) to see the picture.

The diagram shows the main classes and their relationships. It focuses on the application architecture rather than every field and helper method.

~~~mermaid
classDiagram
    class Main {
        +main() void
    }
    class JsonSerializable {
        <<interface>>
        +toJson() String
    }
    class Person {
        <<abstract>>
        -int id
        -String name
        -List skills
        -List interests
        +getRole()* String
        +getYear() String
        +searchFields() List
        +toProfileJson() String
    }
    class Student {
        -String year
        +getRole() String
        +getYear() String
        +toJson() String
    }
    class Teacher {
        -String designation
        +getRole() String
        +toJson() String
    }
    class Post {
        -PostType type
        -int spots
        +isFull() boolean
    }
    class PostType {
        <<enumeration>>
        STUDY
        PROJECT
        RESEARCH
        CLUB
        OPPORTUNITY
        FACULTY
    }
    class ChatMessage
    class Request
    class CampusStore {
        +join()
        +connect()
        +sendChat()
        +stateJson()
    }
    class CampusBot {
        +reply() String
    }
    class SessionManager {
        +find()
        +add()
    }
    class Accounts {
        +register()
        +login()
        +logout()
    }
    class Project {
        +join()
        +leave()
        +post()
        +toJson()
    }
    class CallManager {
        +route()
    }
    class SupabasePersistence {
        +load()
        +save()
    }
    class SupabaseStorage {
        +uploadObject()
        +downloadObject()
    }
    class ProjectApi {
        +route()
        +saveNow()
    }
    class ApiHandler {
        +handle()
    }
    class StaticHandler {
        +handle()
    }
    class RateLimiter {
        +allow() boolean
    }
    class Http {
        +checkRequest()
        +clientIp()
        +setCookie()
    }
    class CampusException {
        -int status
    }

    JsonSerializable <|.. Person
    JsonSerializable <|.. Post
    JsonSerializable <|.. ChatMessage
    Person <|-- Student
    Person <|-- Teacher
    Post --> PostType

    Main --> ApiHandler
    Main --> StaticHandler
    Main --> ProjectApi
    ApiHandler --> SessionManager
    ApiHandler --> ProjectApi
    ApiHandler o-- RateLimiter
    ApiHandler ..> Http
    StaticHandler ..> Http

    CampusStore o-- Person
    CampusStore o-- Post
    CampusStore o-- Request
    CampusStore o-- ChatMessage
    CampusStore ..> CampusBot
    SessionManager o-- CampusStore

    ProjectApi o-- Accounts
    ProjectApi o-- Project
    ProjectApi o-- CallManager
    ProjectApi o-- SupabasePersistence
    ProjectApi o-- SupabaseStorage
    ProjectApi o-- RateLimiter

    Project ..> CampusException
    CampusStore ..> CampusException
    Accounts ..> CampusException
    CallManager ..> CampusException
~~~
