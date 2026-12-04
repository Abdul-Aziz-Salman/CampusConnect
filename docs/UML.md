# CampusConnect: class diagram

Paste the block into https://mermaid.live (or view it on GitHub) to see the picture.

```mermaid
classDiagram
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
    class Student { -String year }
    class Teacher { -String designation }
    class Post { -PostType type  -int spots  +isFull() boolean }
    class PostType { <<enumeration>> STUDY PROJECT RESEARCH CLUB OPPORTUNITY FACULTY }
    class ChatMessage
    class Request
    class CampusStore { +join() +connect() +sendChat() +stateJson() }
    class CampusBot { +reply() String }
    class SessionManager { +find() +add() }
    class Accounts { +register() +login() +logout() }
    class Project { +join() +leave() +post() +toJson() }
    class ProjectApi { +route() }
    class ApiHandler { +handle() }
    class StaticHandler { +handle() }
    class RateLimiter { +allow() boolean }
    class Http { +checkRequest() +clientIp() +setCookie() }
    class CampusException { -int status }

    JsonSerializable <|.. Person
    JsonSerializable <|.. Post
    JsonSerializable <|.. ChatMessage
    Person <|-- Student
    Person <|-- Teacher
    Post --> PostType
    CampusStore o-- Person
    CampusStore o-- Post
    CampusStore o-- Request
    CampusStore o-- ChatMessage
    CampusStore ..> CampusBot
    SessionManager o-- CampusStore
    ProjectApi o-- Accounts
    ProjectApi o-- Project
    ApiHandler --> SessionManager
    ApiHandler --> ProjectApi
    ApiHandler o-- RateLimiter
    ApiHandler ..> Http
    StaticHandler ..> Http
    ProjectApi o-- RateLimiter
    CampusStore ..> CampusException
    Project ..> CampusException
```
